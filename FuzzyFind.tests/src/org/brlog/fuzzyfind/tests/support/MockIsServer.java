package org.brlog.fuzzyfind.tests.support;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import javax.net.ssl.SSLContext;

import org.brlog.fuzzyfind.model.ServerProfile;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;

/**
 * In-process stand-in for an Integration Server. It serves FIXTURES (files named ASSUMED_*, invented from the
 * response shapes assumed in ResponseMapper) and programmable overrides. This is a mock: it proves our client code,
 * not the real server's behaviour.
 */
public final class MockIsServer implements AutoCloseable {
	public static final String USER = "tester";
	public static final String PASSWORD = "s3cret!pw-Z9";
	private static final String FIXTURE_DIR = "/org/brlog/fuzzyfind/tests/fixtures/";

	/** A canned answer. */
	public static final class Response {
		final int status;
		final byte[] body;
		final long delayMillis;
		String location;

		public Response(int status, byte[] body, long delayMillis) {
			this.status = status;
			this.body = body;
			this.delayMillis = delayMillis;
		}

		public static Response ok(String json) {
			return new Response(200, json.getBytes(StandardCharsets.UTF_8), 0);
		}

		public static Response status(int code, String body) {
			return new Response(code, body.getBytes(StandardCharsets.UTF_8), 0);
		}

		public static Response delayed(String json, long millis) {
			return new Response(200, json.getBytes(StandardCharsets.UTF_8), millis);
		}

		public static Response redirect(String location) {
			Response r = new Response(302, new byte[0], 0);
			r.location = location;
			return r;
		}
	}

	private final HttpServer server;
	private final boolean tls;
	private final List<String> log = Collections.synchronizedList(new ArrayList<>());
	private final Map<String, Response> overrides = new ConcurrentHashMap<>();
	private final Map<String, Response> nodeOverrides = new ConcurrentHashMap<>();
	private final AtomicInteger badAuth = new AtomicInteger();
	private volatile String expectedAuth = "Basic "
			+ Base64.getEncoder().encodeToString((USER + ":" + PASSWORD).getBytes(StandardCharsets.UTF_8));

	private MockIsServer(HttpServer server, boolean tls) {
		this.server = server;
		this.tls = tls;
		server.createContext("/", this::handle);
		server.setExecutor(Executors.newFixedThreadPool(8, r -> {
			Thread t = new Thread(r, "mock-is");
			t.setDaemon(true);
			return t;
		}));
		server.start();
	}

	public static MockIsServer http() throws IOException {
		return new MockIsServer(HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0), false);
	}

	public static MockIsServer https(SSLContext ctx) throws IOException {
		HttpsServer s = HttpsServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		s.setHttpsConfigurator(new HttpsConfigurator(ctx));
		return new MockIsServer(s, true);
	}

	public int port() {
		return server.getAddress().getPort();
	}

	public ServerProfile.Builder profileBuilder(String id) {
		return ServerProfile.builder().id(id).name("mock-" + id)
				.protocol(tls ? ServerProfile.Protocol.HTTPS : ServerProfile.Protocol.HTTP)
				.host("127.0.0.1").port(port()).username(USER).connectTimeoutMillis(2000).readTimeoutMillis(5000);
	}

	public ServerProfile profile(String id) {
		return profileBuilder(id).build();
	}

	/** Requests seen, e.g. {@code GET /invoke/wm.server.ns/getNodeList?package=PkgA}. Never contains headers. */
	public List<String> requestLog() {
		synchronized (log) {
			return new ArrayList<>(log);
		}
	}

	public int badAuthCount() {
		return badAuth.get();
	}

	public void clearLog() {
		log.clear();
	}

	/** Pass null for pkg/ns to match any. Namespace "" is the package root. */
	public void override(String service, String pkg, String ns, Response r) {
		overrides.put(key(service, pkg, ns), r);
	}

	/** Answer of {@code wm.server.ns:getNode} for one fully qualified name ({@code name=} parameter). */
	public void overrideNode(String qualifiedName, Response r) {
		nodeOverrides.put(qualifiedName, r);
	}

	public void removeOverride(String service, String pkg, String ns) {
		overrides.remove(key(service, pkg, ns));
	}

	public void clearOverrides() {
		overrides.clear();
	}

	private static String key(String service, String pkg, String ns) {
		return service + "|" + (pkg == null ? "*" : pkg) + "|" + (ns == null ? "*" : ns);
	}

	@Override
	public void close() {
		server.stop(0);
	}

	// ---------------------------------------------------------------- helpers for generated JSON

	public static String nodeList(String... itemsJson) {
		return "{\"nodeList\":[" + String.join(",", itemsJson) + "]}";
	}

	public static String folder(String ns) {
		return "{\"node_nsName\":\"" + ns + "\",\"node_type\":\"interface\"}";
	}

	public static String service(String qualified) {
		return "{\"node_nsName\":\"" + qualified + "\",\"node_type\":\"service\",\"svc_type\":\"flow\"}";
	}

	public static String service(String qualified, String comment) {
		return "{\"node_nsName\":\"" + qualified + "\",\"node_type\":\"service\",\"svc_type\":\"flow\",\"node_comment\":\""
				+ comment + "\"}";
	}

	public static String packages(String... names) {
		StringBuilder sb = new StringBuilder("{\"packages\":[");
		for (int i = 0; i < names.length; i++) {
			sb.append(i == 0 ? "" : ",").append("{\"name\":\"").append(names[i]).append("\",\"enabled\":\"true\"}");
		}
		return sb.append("]}").toString();
	}

	// ---------------------------------------------------------------- handler

	private void handle(HttpExchange ex) throws IOException {
		try {
			String method = ex.getRequestMethod();
			String rawQuery = ex.getRequestURI().getRawQuery();
			log.add(method + " " + ex.getRequestURI().getRawPath() + (rawQuery == null ? "" : "?" + rawQuery));
			String auth = ex.getRequestHeaders().getFirst("Authorization");
			if (auth == null || !auth.equals(expectedAuth)) {
				badAuth.incrementAndGet();
				send(ex, Response.status(401, "{\"$error\":\"Unauthorized\"}"));
				return;
			}
			String path = ex.getRequestURI().getPath();
			String[] seg = path.split("/");
			if (seg.length != 4 || !seg[1].equals("invoke")) {
				send(ex, Response.status(404, "{}"));
				return;
			}
			String service = seg[2] + ":" + seg[3];
			Map<String, String> q = query(rawQuery);
			String pkg = q.get("package");
			String ns = q.containsKey("interface") ? q.get("interface") : "";
			Response r = service.equals("wm.server.ns:getNode") ? nodeOverrides.get(q.get("name")) : null;
			if (r == null) {
				r = overrides.get(key(service, pkg, ns));
			}
			if (r == null) {
				r = overrides.get(key(service, pkg, null));
			}
			if (r == null) {
				r = overrides.get(key(service, null, null));
			}
			if (r == null) {
				r = fixture(service, pkg, ns);
			}
			if (r.delayMillis > 0) {
				try {
					Thread.sleep(r.delayMillis);
				} catch (InterruptedException ie) {
					Thread.currentThread().interrupt();
				}
			}
			send(ex, r);
		} catch (IOException | RuntimeException e) {
			try {
				ex.close();
			} catch (RuntimeException ignore) {
				// connection already gone
			}
		}
	}

	private static Map<String, String> query(String raw) {
		Map<String, String> m = new HashMap<>();
		if (raw == null) {
			return m;
		}
		for (String kv : raw.split("&")) {
			int eq = kv.indexOf('=');
			if (eq > 0) {
				m.put(URLDecoder.decode(kv.substring(0, eq), StandardCharsets.UTF_8),
						URLDecoder.decode(kv.substring(eq + 1), StandardCharsets.UTF_8));
			}
		}
		return m;
	}

	private Response fixture(String service, String pkg, String ns) throws IOException {
		String shortName = service.substring(service.indexOf(':') + 1);
		String file = "ASSUMED_" + shortName;
		if (service.equals("wm.server.ns:getNodeList")) {
			file += "_" + pkg + "_" + (ns.isEmpty() ? "root" : ns);
		}
		file += ".json";
		try (InputStream in = MockIsServer.class.getResourceAsStream(FIXTURE_DIR + file)) {
			if (in == null) {
				if (service.equals("wm.server.ns:getNodeList")) {
					return Response.ok("{\"nodeList\":[]}");
				}
				return Response.status(404, "{\"$error\":\"service not found\"}");
			}
			ByteArrayOutputStream bos = new ByteArrayOutputStream();
			in.transferTo(bos);
			return new Response(200, bos.toByteArray(), 0);
		}
	}

	private void send(HttpExchange ex, Response r) throws IOException {
		ex.getResponseHeaders().set("Content-Type", "application/json");
		if (r.location != null) {
			ex.getResponseHeaders().set("Location", r.location);
		}
		ex.sendResponseHeaders(r.status, r.body.length == 0 ? -1 : r.body.length);
		if (r.body.length > 0) {
			try (OutputStream os = ex.getResponseBody()) {
				os.write(r.body);
			}
		}
		ex.close();
	}
}
