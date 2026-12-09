package org.brlog.fuzzyfind.tests.connector;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.brlog.fuzzyfind.connector.CancellationToken;
import org.brlog.fuzzyfind.connector.ConnectionStatus;
import org.brlog.fuzzyfind.connector.ConnectorException;
import org.brlog.fuzzyfind.connector.ConnectorException.ErrorKind;
import org.brlog.fuzzyfind.connector.CredentialsProvider;
import org.brlog.fuzzyfind.connector.HttpInvokeConnector;
import org.brlog.fuzzyfind.connector.HttpInvokeConnectorFactory;
import org.brlog.fuzzyfind.connector.IsConnector;
import org.brlog.fuzzyfind.connector.ReadOnlyServiceAllowlist;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.ArtifactType;
import org.brlog.fuzzyfind.model.PackageInfo;
import org.brlog.fuzzyfind.model.ServerProfile;
import org.brlog.fuzzyfind.tests.support.MockIsServer;
import org.brlog.fuzzyfind.tests.support.MockIsServer.Response;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** MOCK-SERVER tests (invented ASSUMED_* fixtures); they are not integration tests against a real Integration Server. */
class HttpInvokeConnectorMockServerTest {
	private static final CredentialsProvider GOOD = p -> MockIsServer.PASSWORD.toCharArray();
	private static final String WM_NODE_LIST = "wm.server.ns:getNodeList";
	private static final String WM_PACKAGE_LIST = "wm.server.packages:packageList";

	private MockIsServer server;

	@BeforeEach
	void start() throws Exception {
		server = MockIsServer.http();
	}

	@AfterEach
	void stop() {
		server.close();
	}

	private IsConnector connector(CredentialsProvider c) {
		return new HttpInvokeConnectorFactory().create(server.profile("p1"), c);
	}

	@Test
	void listsPackagesFromFixtureIgnoringUnknownFields() throws Exception {
		try (IsConnector c = connector(GOOD)) {
			List<PackageInfo> pkgs = c.listPackages(CancellationToken.NONE);
			assertEquals(4, pkgs.size());
			PackageInfo a = pkgs.get(0);
			assertEquals("PkgA", a.name());
			assertEquals("Package A", a.description());
			assertEquals("1.2", a.version());
			assertTrue(a.enabled());
			assertFalse(pkgs.get(2).enabled());
		}
	}

	@Test
	void listsRootAndNestedChildrenWithTypesAndMetadata() throws Exception {
		try (IsConnector c = connector(GOOD)) {
			List<ArtifactRecord> root = c.listChildren("PkgA", "", CancellationToken.NONE);
			assertEquals(2, root.size());
			assertEquals(ArtifactType.FOLDER, root.get(0).type());
			assertEquals("pkga.util", root.get(0).id().qualifiedName());
			assertEquals("util", root.get(0).name());
			assertEquals("pkga", root.get(0).namespace());
			assertEquals("p1", root.get(0).id().profileId());

			List<ArtifactRecord> util = c.listChildren("PkgA", "pkga.util", CancellationToken.NONE);
			assertEquals(6, util.size());
			assertEquals(ArtifactType.SERVICE_FLOW, util.get(0).type());
			assertEquals("pkga.util:trimString", util.get(0).id().qualifiedName());
			assertEquals("trimString", util.get(0).name());
			assertEquals("Trims a string", util.get(0).description());
			assertEquals("service", util.get(0).extra().get("rawType"));
			assertEquals(ArtifactType.SERVICE_JAVA, util.get(1).type());
			assertEquals(ArtifactType.DOCUMENT_TYPE, util.get(2).type());
			assertEquals(ArtifactType.TRIGGER, util.get(3).type());
			assertEquals(ArtifactType.ADAPTER_CONNECTION, util.get(4).type());
			assertEquals("Some Future Kind", util.get(5).type().displayName());
			assertEquals("someFutureKind", util.get(5).extra().get("rawType"));

			List<ArtifactRecord> orders = c.listChildren("PkgA", "pkga.orders", CancellationToken.NONE);
			assertEquals(java.time.Instant.parse("2024-03-01T10:00:00Z").toEpochMilli(),
					orders.get(1).lastModified().longValue());
		}
	}

	@Test
	void toleratesAlternativeShapesAndRelativeNames() throws Exception {
		try (IsConnector c = connector(GOOD)) {
			List<ArtifactRecord> root = c.listChildren("PkgB", "", CancellationToken.NONE);
			assertEquals("pkgb.f", root.get(0).id().qualifiedName());
			assertEquals(ArtifactType.FOLDER, root.get(0).type());
			List<ArtifactRecord> f = c.listChildren("PkgB", "pkgb.f", CancellationToken.NONE);
			assertEquals(3, f.size());
			assertEquals("pkgb.f:adapterSvc", f.get(1).id().qualifiedName());
			assertEquals(ArtifactType.SERVICE_ADAPTER, f.get(1).type());
			assertEquals(ArtifactType.SCHEMA_XML, f.get(2).type());
		}
	}

	@Test
	void wrongPasswordMapsToAuthAndNeverLeaksCredentials() throws Exception {
		char[] wrong = "wrong-pw-Q7".toCharArray();
		CredentialsProvider bad = p -> wrong.clone();
		try (IsConnector c = connector(bad)) {
			ConnectorException e = assertThrows(ConnectorException.class, () -> c.listPackages(CancellationToken.NONE));
			assertEquals(ErrorKind.AUTH, e.kind());
			ConnectionStatus st = c.testConnection();
			assertFalse(st.isOk());
			assertEquals(ErrorKind.AUTH, st.errorKind());
			assertNoSecrets(e.getMessage(), st.message(), st.toString(), String.valueOf(e.getCause()),
					String.valueOf(e.getSuppressed().length));
			assertNoSecrets(server.requestLog().toString());
		}
		assertTrue(server.badAuthCount() >= 2);
	}

	@Test
	void missingPasswordIsAuthWithoutAnyRequest() throws Exception {
		try (IsConnector c = connector(p -> null)) {
			ConnectorException e = assertThrows(ConnectorException.class, () -> c.listPackages(CancellationToken.NONE));
			assertEquals(ErrorKind.AUTH, e.kind());
		}
		assertTrue(server.requestLog().isEmpty());
	}

	@Test
	void passwordArrayIsZeroedAfterUse() throws Exception {
		AtomicReference<char[]> handed = new AtomicReference<>();
		CredentialsProvider spy = p -> {
			char[] pw = MockIsServer.PASSWORD.toCharArray();
			handed.set(pw);
			return pw;
		};
		try (IsConnector c = connector(spy)) {
			c.listPackages(CancellationToken.NONE);
		}
		char[] pw = handed.get();
		char[] zero = new char[pw.length];
		assertTrue(Arrays.equals(zero, pw), "password array must be overwritten with zeros");
	}

	@Test
	void forbiddenMapsToForbidden() throws Exception {
		server.override(WM_NODE_LIST, "PkgA", "", Response.status(403, "{}"));
		try (IsConnector c = connector(GOOD)) {
			ConnectorException e = assertThrows(ConnectorException.class,
					() -> c.listChildren("PkgA", "", CancellationToken.NONE));
			assertEquals(ErrorKind.FORBIDDEN, e.kind());
		}
	}

	@Test
	void errorDocumentWithAccessWordingIsForbiddenOtherwiseProtocol() throws Exception {
		server.override(WM_NODE_LIST, "PkgA", "", Response.status(500,
				"{\"$error\":\"Access denied: not authorized\",\"$errorType\":\"AccessException\"}"));
		server.override(WM_NODE_LIST, "PkgB", "", Response.ok("{\"$error\":\"boom\"}"));
		try (IsConnector c = connector(GOOD)) {
			assertEquals(ErrorKind.FORBIDDEN, assertThrows(ConnectorException.class,
					() -> c.listChildren("PkgA", "", CancellationToken.NONE)).kind());
			assertEquals(ErrorKind.PROTOCOL, assertThrows(ConnectorException.class,
					() -> c.listChildren("PkgB", "", CancellationToken.NONE)).kind());
		}
	}

	@Test
	void unknownServiceIsUnsupported() throws Exception {
		server.override(WM_NODE_LIST, null, null, Response.status(404, "{}"));
		try (IsConnector c = connector(GOOD)) {
			assertEquals(ErrorKind.UNSUPPORTED, assertThrows(ConnectorException.class,
					() -> c.listChildren("PkgA", "", CancellationToken.NONE)).kind());
		}
	}

	@Test
	void slowServerMapsToTimeout() throws Exception {
		server.override(WM_PACKAGE_LIST, null, null, Response.delayed("{\"packages\":[]}", 3000));
		ServerProfile p = server.profileBuilder("p1").readTimeoutMillis(400).build();
		try (IsConnector c = new HttpInvokeConnectorFactory().create(p, GOOD)) {
			long t0 = System.nanoTime();
			ConnectorException e = assertThrows(ConnectorException.class, () -> c.listPackages(CancellationToken.NONE));
			assertEquals(ErrorKind.TIMEOUT, e.kind());
			assertTrue((System.nanoTime() - t0) / 1_000_000 < 2500, "must not wait for the slow server");
		}
	}

	@Test
	void malformedBodiesMapToProtocol() throws Exception {
		try (IsConnector c = connector(GOOD)) {
			for (String body : new String[] { "{\"packages\":[{\"name\":", "<html>login</html>", "[1,2", "{} trailing" }) {
				server.override(WM_PACKAGE_LIST, null, null, Response.ok(body));
				ConnectorException e = assertThrows(ConnectorException.class,
						() -> c.listPackages(CancellationToken.NONE), body);
				assertEquals(ErrorKind.PROTOCOL, e.kind(), body);
			}
			server.override(WM_PACKAGE_LIST, null, null, Response.status(500, "oops"));
			assertEquals(ErrorKind.PROTOCOL,
					assertThrows(ConnectorException.class, () -> c.listPackages(CancellationToken.NONE)).kind());
		}
	}

	@Test
	void redirectsAreNeverFollowed() throws Exception {
		server.override(WM_PACKAGE_LIST, null, null, Response.redirect("http://127.0.0.1:1/evil"));
		try (IsConnector c = connector(GOOD)) {
			assertEquals(ErrorKind.PROTOCOL,
					assertThrows(ConnectorException.class, () -> c.listPackages(CancellationToken.NONE)).kind());
		}
		assertEquals(1, server.requestLog().size());
	}

	@Test
	void oversizedResponseIsRejected() throws Exception {
		byte[] big = new byte[HttpInvokeConnector.MAX_RESPONSE_BYTES + 1024];
		Arrays.fill(big, (byte) ' ');
		server.override(WM_PACKAGE_LIST, null, null, new Response(200, big, 0));
		try (IsConnector c = connector(GOOD)) {
			ConnectorException e = assertThrows(ConnectorException.class, () -> c.listPackages(CancellationToken.NONE));
			assertEquals(ErrorKind.PROTOCOL, e.kind());
		}
	}

	@Test
	void connectionRefusedMapsToNetwork() throws Exception {
		int port = server.port();
		server.close();
		ServerProfile p = ServerProfile.builder().id("p1").name("x").host("127.0.0.1").port(port).username("u")
				.connectTimeoutMillis(1000).build();
		try (IsConnector c = new HttpInvokeConnectorFactory().create(p, GOOD)) {
			assertEquals(ErrorKind.NETWORK,
					assertThrows(ConnectorException.class, () -> c.listPackages(CancellationToken.NONE)).kind());
		}
		server = MockIsServer.http(); // so @AfterEach has something to close
	}

	@Test
	void cancelledTokenSendsNothing() throws Exception {
		try (IsConnector c = connector(GOOD)) {
			ConnectorException e = assertThrows(ConnectorException.class, () -> c.listPackages(() -> true));
			assertTrue(e instanceof HttpInvokeConnector.RequestCancelledException);
		}
		assertTrue(server.requestLog().isEmpty());
	}

	@Test
	void cancellationInterruptsARunningRequest() throws Exception {
		server.override(WM_PACKAGE_LIST, null, null, Response.delayed("{\"packages\":[]}", 5000));
		AtomicBoolean cancel = new AtomicBoolean();
		new Thread(() -> {
			try {
				Thread.sleep(300);
			} catch (InterruptedException ignore) {
				// test thread
			}
			cancel.set(true);
		}).start();
		try (IsConnector c = connector(GOOD)) {
			long t0 = System.nanoTime();
			assertThrows(HttpInvokeConnector.RequestCancelledException.class, () -> c.listPackages(cancel::get));
			assertTrue((System.nanoTime() - t0) / 1_000_000 < 3000);
		}
	}

	@Test
	void onlyAllowlistedGetRequestsAreSent() throws Exception {
		try (IsConnector c = connector(GOOD)) {
			c.testConnection();
			c.listPackages(CancellationToken.NONE);
			c.listChildren("PkgA", "pkga.util", CancellationToken.NONE);
			c.getNodeMetadata("PkgA", "pkga.util:trimString", CancellationToken.NONE);
			((org.brlog.fuzzyfind.connector.IsEnrichmentSource) c).triggerDetails(CancellationToken.NONE);
			((org.brlog.fuzzyfind.connector.IsEnrichmentSource) c).scheduledTasks(CancellationToken.NONE);
			((org.brlog.fuzzyfind.connector.IsEnrichmentSource) c).adapterConnectionDetails(CancellationToken.NONE);
		}
		List<String> log = server.requestLog();
		assertTrue(log.size() >= 7);
		for (String line : log) {
			assertTrue(line.startsWith("GET /invoke/"), line);
			String path = line.substring(4, line.contains("?") ? line.indexOf('?') : line.length());
			String[] seg = path.split("/");
			String name = seg[2] + ":" + seg[3];
			assertTrue(ReadOnlyServiceAllowlist.isAllowed(name), "not allowlisted: " + name);
			assertFalse(line.toLowerCase().contains("password"), line);
		}
		assertTrue(log.contains("GET /invoke/wm.server.ns/getNodeList?package=PkgA&interface=pkga.util"));
	}

	@Test
	void enrichmentListingsParse() throws Exception {
		try (IsConnector c = connector(GOOD)) {
			org.brlog.fuzzyfind.connector.IsEnrichmentSource e = (org.brlog.fuzzyfind.connector.IsEnrichmentSource) c;
			Map<String, Map<String, String>> trig = e.triggerDetails(CancellationToken.NONE);
			assertEquals("true", trig.get("pkga.util:orderTrigger").get("trigger.enabled"));
			assertEquals(2, e.scheduledTasks(CancellationToken.NONE).size());
			assertEquals("enabled",
					e.adapterConnectionDetails(CancellationToken.NONE).get("pkga.util:dbConn").get("connection.connectionState"));
		}
	}

	@Test
	void getNodeMetadataReturnsRecordOrEmpty() throws Exception {
		server.override("wm.server.ns:getNode", null, null, Response.ok(
				"{\"node\":{\"node_nsName\":\"a.b:svc\",\"node_type\":\"service\",\"svc_type\":\"flow\",\"node_comment\":\"hi\"}}"));
		try (IsConnector c = connector(GOOD)) {
			ArtifactRecord r = c.getNodeMetadata("PkgA", "a.b:svc", CancellationToken.NONE).get();
			assertEquals("hi", r.description());
			server.override("wm.server.ns:getNode", null, null, Response.ok("{\"node\":null}"));
			assertTrue(c.getNodeMetadata("PkgA", "a.b:svc", CancellationToken.NONE).isEmpty());
			server.override("wm.server.ns:getNode", null, null, Response.ok(""));
			assertTrue(c.getNodeMetadata("PkgA", "a.b:svc", CancellationToken.NONE).isEmpty());
		}
	}

	@Test
	void testConnectionReportsOk() {
		try (IsConnector c = connector(GOOD)) {
			ConnectionStatus st = c.testConnection();
			assertTrue(st.isOk(), st.message());
			assertTrue(st.serverInfo().contains("4"));
		}
	}

	static void assertNoSecrets(String... texts) {
		String b64 = Base64.getEncoder()
				.encodeToString((MockIsServer.USER + ":" + MockIsServer.PASSWORD).getBytes(StandardCharsets.UTF_8));
		for (String t : texts) {
			if (t == null) {
				continue;
			}
			assertFalse(t.contains(MockIsServer.PASSWORD), t);
			assertFalse(t.contains("wrong-pw-Q7"), t);
			assertFalse(t.contains(b64), t);
			assertFalse(t.toLowerCase().contains("authorization"), t);
			assertFalse(t.toLowerCase().contains("basic "), t);
		}
	}

	@Test
	void proxyOrLoginPageBodiesAreProtocolErrorsNotEmptyResults() throws Exception {
		String[] bodies = { "<html><body>Please log in to the corporate proxy</body></html>",
				"{\"message\":\"session expired\",\"login\":\"/sso\"}", "\"OK\"" };
		for (String body : bodies) {
			server.override(WM_NODE_LIST, null, null, Response.ok(body));
			server.override(WM_PACKAGE_LIST, null, null, Response.ok(body));
			try (IsConnector c = connector(GOOD)) {
				assertEquals(ErrorKind.PROTOCOL,
						assertThrows(ConnectorException.class, () -> c.listChildren("PkgA", "", CancellationToken.NONE))
								.kind(), body);
				assertEquals(ErrorKind.PROTOCOL,
						assertThrows(ConnectorException.class, () -> c.listPackages(CancellationToken.NONE)).kind(), body);
			}
		}
	}

	@Test
	void responseBoundIsAtMostEightMegabytes() {
		assertTrue(HttpInvokeConnector.MAX_RESPONSE_BYTES <= 8 * 1024 * 1024);
	}

	@Test
	void malformedHostBecomesAFailedConnectionNotAnException() throws Exception {
		for (String host : new String[] { "a_b", "a.b:80", "bad host", "[::1", "x%40y" }) {
			ServerProfile p = server.profileBuilder("bad").host(host).build();
			try (IsConnector c = new HttpInvokeConnectorFactory().create(p, GOOD)) {
				ConnectionStatus st = c.testConnection();
				assertFalse(st.isOk(), host);
				ConnectorException e = assertThrows(ConnectorException.class, () -> c.listPackages(CancellationToken.NONE), host);
				assertEquals(ErrorKind.NETWORK, e.kind(), host);
			}
		}
		assertTrue(server.requestLog().isEmpty());
	}
}
