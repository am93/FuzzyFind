package org.brlog.fuzzyfind.connector;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import javax.net.ssl.SSLException;

import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.PackageInfo;
import org.brlog.fuzzyfind.model.ServerProfile;

/**
 * Read-only {@link IsConnector} that calls Integration Server services through the HTTP {@code /invoke} directive
 * ({@code GET <base>/invoke/<folder>/<service>?param=value}, HTTP Basic auth, {@code Accept: application/json}).
 *
 * <p>Safety: only GET is ever sent; every request name goes through {@link ReadOnlyServiceAllowlist#requireAllowed};
 * redirects are never followed; the JVM's default TLS validation and hostname verification are used unchanged (no
 * custom trust manager or {@code SSLParameters}); the password is read per request as a {@code char[]} that is
 * zeroed (together with the intermediate byte buffers) right after the header is built - the derived
 * {@code Authorization} header value is an immutable {@link String} (HTTP client API) that lives until the garbage
 * collector reclaims it and cannot be wiped; nothing is logged; exception messages are scrubbed and carry no cause
 * chain; response bodies are capped at {@link #MAX_RESPONSE_BYTES}.
 *
 * <p>Resources: every connector owns its own {@link HttpClient} and a dedicated daemon executor, and callers must
 * {@link #close()} it (try-with-resources) after each scan or connection test. JDK 17's {@code HttpClient} has no
 * {@code close()}; {@code close()} shuts the executor down and rejects further requests, but the client's selector
 * thread and pooled connections are only released when the client object is garbage collected (they are daemon
 * threads, idle connections time out on their own). Limitation of the JDK, not worked around.
 */
public final class HttpInvokeConnector implements IsConnector, IsEnrichmentSource {
	/** Upper bound for one response body (a single folder listing; bodies are held in memory twice while parsed). */
	public static final int MAX_RESPONSE_BYTES = 8 * 1024 * 1024;

	static final String SVC_PACKAGE_LIST = "wm.server.packages:packageList";
	static final String SVC_NODE_LIST = "wm.server.ns:getNodeList";
	static final String SVC_PACKAGE_INFO = "wm.server.packages:packageInfo";
	static final String SVC_NODE = "wm.server.ns:getNode";
	static final String SVC_TRIGGERS = "wm.server.triggers:getTriggerReport";
	static final String SVC_SCHEDULER = "pub.scheduler:getUserTaskList";
	static final String SVC_ADAPTER_CONNECTIONS = "wm.art.admin.connection:listAllResources";

	private static final AtomicInteger THREAD_COUNTER = new AtomicInteger();

	/** Thrown when the caller's {@link CancellationToken} fired while a request was in flight. */
	public static final class RequestCancelledException extends ConnectorException {
		private static final long serialVersionUID = 1L;

		public RequestCancelledException() {
			super(ErrorKind.NETWORK, "Request cancelled");
		}
	}

	private static final class ResponseTooLargeException extends IOException {
		private static final long serialVersionUID = 1L;

		ResponseTooLargeException() {
			super("response too large");
		}
	}

	private final ServerProfile profile;
	private final CredentialsProvider credentials;
	private final ExecutorService executor;
	private final HttpClient client;
	private volatile boolean closed;
	private volatile ScanTrace trace;
	/** Digest of the last successfully parsed body and its trace entry / text (one scan thread per connector). */
	private String lastDigest;
	private String lastBodyText;
	private ScanTrace.Entry lastEntry;

	public HttpInvokeConnector(ServerProfile profile, CredentialsProvider credentials) {
		this.profile = java.util.Objects.requireNonNull(profile, "profile");
		this.credentials = java.util.Objects.requireNonNull(credentials, "credentials");
		this.executor = Executors.newCachedThreadPool(r -> {
			Thread t = new Thread(r, "fuzzyfind-http-" + THREAD_COUNTER.incrementAndGet());
			t.setDaemon(true);
			return t;
		});
		// No SSLContext/SSLParameters/Authenticator customisation on purpose: default JVM trust and host name checks.
		this.client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
				.connectTimeout(Duration.ofMillis(profile.connectTimeoutMillis()))
				.followRedirects(HttpClient.Redirect.NEVER).executor(executor).build();
	}

	/** Diagnostic trace of every request; null disables tracing. */
	public void setTrace(ScanTrace trace) {
		this.trace = trace;
	}

	// ------------------------------------------------------------------ IsConnector

	@Override
	public ConnectionStatus testConnection() {
		long t0 = System.nanoTime();
		try {
			List<PackageInfo> pkgs = listPackages(CancellationToken.NONE);
			return ConnectionStatus.ok(pkgs.size() + " packages visible", elapsedMillis(t0));
		} catch (ConnectorException e) {
			return ConnectionStatus.failed(e.kind(), e.getMessage(), elapsedMillis(t0));
		} catch (RuntimeException e) {
			return ConnectionStatus.failed(ConnectorException.ErrorKind.PROTOCOL,
					"Unexpected error: " + e.getClass().getSimpleName(), elapsedMillis(t0));
		}
	}

	@Override
	public List<PackageInfo> listPackages(CancellationToken cancel) throws ConnectorException {
		Object json = invoke(SVC_PACKAGE_LIST, Collections.emptyMap(), cancel);
		if (json == null) {
			throw new ConnectorException(ConnectorException.ErrorKind.PROTOCOL, "Empty package list response");
		}
		return ResponseMapper.packages(json);
	}

	@Override
	public List<ArtifactRecord> listChildren(String packageName, String namespace, CancellationToken cancel)
			throws ConnectorException {
		return listNodes(packageName, namespace, namespace, cancel).records();
	}

	@Override
	public NodeListing listNodes(String packageName, String requestInterface, String namespace,
			CancellationToken cancel) throws ConnectorException {
		Map<String, String> params = new LinkedHashMap<>();
		params.put("package", packageName);
		if (requestInterface != null && !requestInterface.isEmpty()) {
			params.put("interface", requestInterface);
		}
		Object json = invoke(SVC_NODE_LIST, params, cancel);
		if (json == null) {
			return new NodeListing(Collections.emptyList(), lastDigest);
		}
		ScanTrace t = trace;
		List<ArtifactRecord> recs;
		TypeSurvey survey = t == null ? null : new TypeSurvey();
		try {
			recs = ResponseMapper.nodes(json, profile.id(), packageName, namespace, survey);
		} catch (ConnectorException e) {
			traceFailure(t, e);
			throw e;
		}
		if (t != null) {
			int items = 0;
			for (ArtifactRecord r : recs) {
				if (!r.type().equals(org.brlog.fuzzyfind.model.ArtifactType.FOLDER)) {
					items++;
				}
			}
			t.annotate(lastEntry, "mapped items=" + items + " folders=" + (recs.size() - items));
			t.typeSurvey(lastEntry, survey);
			if (items == 0) {
				t.sample(lastEntry, lastBodyText);
			}
		}
		return new NodeListing(recs, lastDigest);
	}

	@Override
	public List<String> listPackageServices(String packageName, CancellationToken cancel) throws ConnectorException {
		Map<String, String> params = new LinkedHashMap<>();
		params.put("package", packageName);
		Object json = invoke(SVC_PACKAGE_INFO, params, cancel);
		ScanTrace t = trace;
		List<String> out;
		try {
			out = ResponseMapper.packageServices(json);
		} catch (ConnectorException e) {
			traceFailure(t, e);
			throw e;
		}
		if (t != null) {
			t.annotate(lastEntry, "services=" + out.size());
			if (out.isEmpty()) {
				t.sample(lastEntry, lastBodyText);
			}
		}
		return out;
	}

	@Override
	public Optional<ArtifactRecord> getNodeMetadata(String packageName, String qualifiedName, CancellationToken cancel)
			throws ConnectorException {
		Map<String, String> params = new LinkedHashMap<>();
		params.put("name", qualifiedName);
		Object json = invoke(SVC_NODE, params, cancel);
		if (json == null) {
			return Optional.empty();
		}
		ScanTrace t = trace;
		TypeSurvey survey = t == null ? null : new TypeSurvey();
		Optional<ArtifactRecord> r;
		try {
			r = ResponseMapper.node(json, profile.id(), packageName, qualifiedName, survey);
		} catch (ConnectorException e) {
			traceFailure(t, e);
			throw e;
		}
		if (t != null) {
			t.annotate(lastEntry, r.isPresent() ? "type=" + r.get().type().displayName() : "no node in answer");
			if (r.isEmpty() || r.get().type().equals(org.brlog.fuzzyfind.model.ArtifactType.UNKNOWN)) {
				t.sample(lastEntry, lastBodyText);
			}
			t.resolvedSurvey(survey);
		}
		return r;
	}

	@Override
	public void close() {
		closed = true;
		executor.shutdownNow();
	}

	// ------------------------------------------------------------------ IsEnrichmentSource

	@Override
	public Map<String, Map<String, String>> triggerDetails(CancellationToken cancel) throws ConnectorException {
		Object json = invoke(SVC_TRIGGERS, Collections.emptyMap(), cancel);
		return json == null ? Collections.emptyMap() : ResponseMapper.triggerDetails(json);
	}

	@Override
	public List<ScheduledTask> scheduledTasks(CancellationToken cancel) throws ConnectorException {
		Object json = invoke(SVC_SCHEDULER, Collections.emptyMap(), cancel);
		return json == null ? Collections.emptyList() : ResponseMapper.scheduledTasks(json);
	}

	@Override
	public Map<String, Map<String, String>> adapterConnectionDetails(CancellationToken cancel)
			throws ConnectorException {
		Object json = invoke(SVC_ADAPTER_CONNECTIONS, Collections.emptyMap(), cancel);
		return json == null ? Collections.emptyMap() : ResponseMapper.adapterConnections(json);
	}

	// ------------------------------------------------------------------ HTTP

	/** Relative request path for an allowlisted {@code folder:service} name, e.g. {@code /invoke/a.b/svc}. */
	static String pathFor(String serviceName) {
		int colon = serviceName.indexOf(':');
		return "/invoke/" + serviceName.substring(0, colon) + "/" + serviceName.substring(colon + 1);
	}

	/**
	 * @return the parsed JSON body, or null for an empty body
	 */
	private Object invoke(String serviceName, Map<String, String> params, CancellationToken cancel)
			throws ConnectorException {
		ReadOnlyServiceAllowlist.requireAllowed(serviceName);
		if (closed) {
			throw new ConnectorException(ConnectorException.ErrorKind.NETWORK, "Connector is closed");
		}
		if (cancel.isCancelled()) {
			throw new RequestCancelledException();
		}
		StringBuilder url = new StringBuilder(profile.baseUrl()).append(pathFor(serviceName));
		char sep = '?';
		for (Map.Entry<String, String> e : params.entrySet()) {
			url.append(sep).append(URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8)).append('=')
					.append(URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8));
			sep = '&';
		}
		URI uri;
		try {
			uri = URI.create(url.toString());
		} catch (IllegalArgumentException e) {
			throw new ConnectorException(ConnectorException.ErrorKind.NETWORK, "Invalid server address");
		}
		String scheme = uri.getScheme();
		if (uri.getHost() == null || uri.getUserInfo() != null || scheme == null
				|| !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))) {
			throw new ConnectorException(ConnectorException.ErrorKind.NETWORK, "Invalid server address");
		}
		String auth = basicAuthHeader();
		HttpRequest request;
		try {
			request = HttpRequest.newBuilder(uri).GET().timeout(Duration.ofMillis(profile.readTimeoutMillis()))
					.header("Accept", "application/json").header("Authorization", auth)
					.header("User-Agent", "FuzzyFind").build();
		} catch (IllegalArgumentException e) {
			throw new ConnectorException(ConnectorException.ErrorKind.NETWORK, "Invalid server address");
		}

		long t0 = System.nanoTime();
		lastDigest = null;
		lastBodyText = null;
		lastEntry = null;
		ScanTrace tr = trace;
		HttpResponse<byte[]> response;
		try {
			response = send(request, cancel);
		} catch (ConnectorException e) {
			if (tr != null) {
				ScanTrace.Entry en = tr.record(serviceName, params, 0, 0, elapsedMillis(t0), "error " + e.kind(), "");
				tr.sample(en, "(no response) " + e.getMessage());
			}
			throw e;
		}
		int code = response.statusCode();
		byte[] body = response.body();
		if (tr != null) {
			lastBodyText = new String(body, 0, Math.min(body.length, 16 * 1024), StandardCharsets.UTF_8);
			lastEntry = tr.record(serviceName, params, code, body.length, elapsedMillis(t0), null, lastBodyText);
			if (code < 200 || code > 299) {
				tr.sample(lastEntry, lastBodyText);
			}
		}
		if (code == 401) {
			throw new ConnectorException(ConnectorException.ErrorKind.AUTH, "Authentication failed (HTTP 401)");
		}
		if (code == 403) {
			throw new ConnectorException(ConnectorException.ErrorKind.FORBIDDEN,
					"Access denied for " + serviceName + " (HTTP 403)");
		}
		if (code == 404) {
			throw new ConnectorException(ConnectorException.ErrorKind.UNSUPPORTED,
					"Service not found on this server: " + serviceName + " (HTTP 404)");
		}
		if (code == 408 || code == 504) {
			throw new ConnectorException(ConnectorException.ErrorKind.TIMEOUT, "Server timeout (HTTP " + code + ")");
		}
		if (code < 200 || code > 299) {
			// 5xx and friends: an error body may tell more (A7 in ResponseMapper), otherwise PROTOCOL.
			try {
				ResponseMapper.checkError(parse(body), "nodeList", "packages");
			} catch (IllegalArgumentException ignore) {
				// not JSON
			}
			throw new ConnectorException(ConnectorException.ErrorKind.PROTOCOL, "Unexpected HTTP status " + code);
		}
		lastDigest = digest(body);
		try {
			return parse(body);
		} catch (IllegalArgumentException e) {
			if (tr != null) {
				tr.annotate(lastEntry, "PROTOCOL: not valid JSON");
				tr.sample(lastEntry, lastBodyText);
			}
			throw new ConnectorException(ConnectorException.ErrorKind.PROTOCOL,
					"Response is not valid JSON (" + serviceName + ")");
		}
	}

	private void traceFailure(ScanTrace t, ConnectorException e) {
		if (t != null) {
			t.annotate(lastEntry, e.kind() + ": " + e.getMessage());
			t.sample(lastEntry, lastBodyText);
		}
	}

	private static String digest(byte[] body) {
		try {
			java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
			byte[] d = md.digest(body);
			StringBuilder sb = new StringBuilder(body.length + ":");
			for (int i = 0; i < 12; i++) {
				sb.append(String.format("%02x", d[i]));
			}
			return sb.toString();
		} catch (java.security.NoSuchAlgorithmException e) {
			return null;
		}
	}

	private static Object parse(byte[] body) {
		String text = new String(body, StandardCharsets.UTF_8);
		if (text.isBlank()) {
			return null;
		}
		return MiniJson.parse(text);
	}

	private HttpResponse<byte[]> send(HttpRequest request, CancellationToken cancel) throws ConnectorException {
		CompletableFuture<HttpResponse<byte[]>> f = client.sendAsync(request,
				info -> new BoundedBodySubscriber(MAX_RESPONSE_BYTES));
		long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(profile.readTimeoutMillis());
		while (true) {
			if (cancel.isCancelled()) {
				f.cancel(true);
				throw new RequestCancelledException();
			}
			long remaining = deadline - System.nanoTime();
			if (remaining <= 0) {
				f.cancel(true);
				throw new ConnectorException(ConnectorException.ErrorKind.TIMEOUT, "Read timeout");
			}
			try {
				return f.get(Math.min(TimeUnit.NANOSECONDS.toMillis(remaining) + 1, 100), TimeUnit.MILLISECONDS);
			} catch (TimeoutException poll) {
				continue;
			} catch (InterruptedException ie) {
				Thread.currentThread().interrupt();
				f.cancel(true);
				throw new RequestCancelledException();
			} catch (ExecutionException ee) {
				throw map(ee.getCause());
			}
		}
	}

	private static ConnectorException map(Throwable t) {
		for (Throwable c = t; c != null; c = c.getCause()) {
			if (c instanceof SSLException) {
				return new ConnectorException(ConnectorException.ErrorKind.TLS,
						"TLS error: " + c.getClass().getSimpleName() + " (certificate or handshake rejected)");
			}
		}
		for (Throwable c = t; c != null; c = c.getCause()) {
			if (c instanceof HttpTimeoutException) {
				return new ConnectorException(ConnectorException.ErrorKind.TIMEOUT, "Connect or read timeout");
			}
			if (c instanceof ResponseTooLargeException) {
				return new ConnectorException(ConnectorException.ErrorKind.PROTOCOL,
						"Response larger than " + MAX_RESPONSE_BYTES + " bytes");
			}
		}
		String cls = t == null ? "unknown" : t.getClass().getSimpleName();
		return new ConnectorException(ConnectorException.ErrorKind.NETWORK, "Network error: " + cls);
	}

	/** Builds the Basic header; the password {@code char[]} and every intermediate byte copy are zeroed, the returned String is not. */
	private String basicAuthHeader() throws ConnectorException {
		char[] pw = credentials.getPassword(profile);
		if (pw == null) {
			throw new ConnectorException(ConnectorException.ErrorKind.AUTH, "No password available for this profile");
		}
		ByteBuffer pwBytes = null;
		byte[] user = null;
		byte[] all = null;
		try {
			pwBytes = StandardCharsets.UTF_8.encode(CharBuffer.wrap(pw));
			user = (profile.username() + ":").getBytes(StandardCharsets.UTF_8);
			all = new byte[user.length + pwBytes.remaining()];
			System.arraycopy(user, 0, all, 0, user.length);
			pwBytes.get(all, user.length, pwBytes.remaining());
			return "Basic " + Base64.getEncoder().encodeToString(all);
		} finally {
			Arrays.fill(pw, '\0');
			if (pwBytes != null && pwBytes.hasArray()) {
				Arrays.fill(pwBytes.array(), (byte) 0);
			}
			if (user != null) {
				Arrays.fill(user, (byte) 0);
			}
			if (all != null) {
				Arrays.fill(all, (byte) 0);
			}
		}
	}

	private static long elapsedMillis(long t0) {
		return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0);
	}

	/** Collects the body but fails once more than {@code max} bytes arrive. */
	private static final class BoundedBodySubscriber implements HttpResponse.BodySubscriber<byte[]> {
		private final CompletableFuture<byte[]> result = new CompletableFuture<>();
		private final ByteArrayOutputStream out = new ByteArrayOutputStream();
		private final int max;
		private Flow.Subscription subscription;
		private boolean done;

		BoundedBodySubscriber(int max) {
			this.max = max;
		}

		@Override
		public void onSubscribe(Flow.Subscription s) {
			this.subscription = s;
			s.request(Long.MAX_VALUE);
		}

		@Override
		public void onNext(List<ByteBuffer> items) {
			if (done) {
				return;
			}
			for (ByteBuffer b : items) {
				if (out.size() + b.remaining() > max) {
					done = true;
					subscription.cancel();
					result.completeExceptionally(new ResponseTooLargeException());
					return;
				}
				byte[] chunk = new byte[b.remaining()];
				b.get(chunk);
				out.write(chunk, 0, chunk.length);
			}
		}

		@Override
		public void onError(Throwable t) {
			if (!done) {
				done = true;
				result.completeExceptionally(t);
			}
		}

		@Override
		public void onComplete() {
			if (!done) {
				done = true;
				result.complete(out.toByteArray());
			}
		}

		@Override
		public java.util.concurrent.CompletionStage<byte[]> getBody() {
			return result;
		}
	}
}
