package org.brlog.fuzzyfind.tests.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import org.brlog.fuzzyfind.connector.CancellationToken;
import org.brlog.fuzzyfind.connector.CredentialsProvider;
import org.brlog.fuzzyfind.connector.HttpInvokeConnectorFactory;
import org.brlog.fuzzyfind.discovery.ArtifactDiscoverer;
import org.brlog.fuzzyfind.discovery.DiscoveryOptions;
import org.brlog.fuzzyfind.index.IndexSnapshot;
import org.brlog.fuzzyfind.model.ArtifactId;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.ArtifactType;
import org.brlog.fuzzyfind.model.ScanReport;
import org.brlog.fuzzyfind.model.ScanStatus;
import org.brlog.fuzzyfind.scan.ScanRunner;
import org.brlog.fuzzyfind.tests.support.InMemoryIndexStore;
import org.brlog.fuzzyfind.tests.support.MockIsServer;
import org.brlog.fuzzyfind.tests.support.MockIsServer.Response;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * The reported bug: only the top level of each package was indexed. These tests walk multi-level trees served by the
 * MOCK server in the two ASSUMED field-name styles (runtime: node_nsName/node_type, declared: name/nodeType).
 */
class NestedTreeMockServerTest {
	private static final CredentialsProvider GOOD = p -> MockIsServer.PASSWORD.toCharArray();
	private static final String PKG_LIST = "wm.server.packages:packageList";
	private static final String NODE_LIST = "wm.server.ns:getNodeList";
	private static final String PKG_INFO = "wm.server.packages:packageInfo";

	private MockIsServer server;
	private InMemoryIndexStore store;
	private final ScanRunner runner = new ScanRunner(new HttpInvokeConnectorFactory(),
			new ArtifactDiscoverer(DiscoveryOptions.defaults().withEnrichment(false)));

	@BeforeEach
	void start() throws Exception {
		server = MockIsServer.http();
		store = new InMemoryIndexStore("s1");
	}

	@AfterEach
	void stop() {
		server.close();
	}

	private ScanReport scan(AtomicInteger maxFound) {
		return runner.run(server.profile("s1"), GOOD, store, CancellationToken.NONE, p -> {
			if (maxFound != null) {
				maxFound.accumulateAndGet(p.artifactsFound(), Math::max);
			}
		});
	}

	private static Set<String> names(IndexSnapshot s) {
		Set<String> out = new HashSet<>();
		for (ArtifactRecord r : s.artifacts()) {
			out.add(r.id().packageName() + "/" + r.id().qualifiedName());
		}
		return out;
	}

	private static String listingOf(String... entries) {
		return MockIsServer.nodeList(entries);
	}

	@Test
	void runtimeStyleFourLevelTreeIsWalkedToTheLeavesAndFoldersAreNotItems() throws Exception {
		server.override(PKG_LIST, null, null, Response.ok(MockIsServer.packages("PkgR")));
		AtomicInteger found = new AtomicInteger();
		ScanReport r = scan(found);
		assertEquals(ScanStatus.SUCCESS, r.status(), r.errors().toString());
		assertEquals(10, r.totalArtifacts());
		assertEquals(10, found.get(), "progress counts items, not folders");
		try (IndexSnapshot s = store.openCurrent().get()) {
			assertEquals(Set.of("PkgR/util:rootLevel", "PkgR/acme:ping", "PkgR/acme.orders:create",
					"PkgR/acme.orders:orderDoc", "PkgR/acme.orders.v1:orderSchema", "PkgR/acme.orders.v1.impl:doIt",
					"PkgR/acme.orders.v1.impl:orderTrg", "PkgR/acme.orders.v1.impl:dbConn", "PkgR/util:trim",
					"PkgR/util:hash"), names(s));
			for (ArtifactRecord rec : s.artifacts()) {
				assertNotEquals(ArtifactType.FOLDER, rec.type(), rec.toString());
			}
			ArtifactRecord deep = s.artifacts().get(new ArtifactId("s1", "PkgR", "acme.orders.v1.impl:doIt")).get();
			assertEquals("doIt", deep.name());
			assertEquals("acme.orders.v1.impl", deep.namespace());
			assertEquals(ArtifactType.SERVICE_JAVA, deep.type());
			assertEquals(ArtifactType.DOCUMENT_TYPE,
					s.artifacts().get(new ArtifactId("s1", "PkgR", "acme.orders:orderDoc")).get().type());
			assertEquals("Create an order",
					s.artifacts().get(new ArtifactId("s1", "PkgR", "acme.orders:create")).get().description());
		}
		// the folder parameter is exactly the folder's own node_nsName: no package prefix, no colon
		List<String> log = server.requestLog();
		assertTrue(log.contains("GET /invoke/wm.server.ns/getNodeList?package=PkgR&interface=acme.orders.v1.impl"),
				log.toString());
		assertTrue(log.stream().noneMatch(l -> l.contains("packageInfo")), "no fallback when the walk finds leaves");
	}

	@Test
	void declaredStyleShortNamesAreResolvedAgainstTheListedFolder() throws Exception {
		server.override(PKG_LIST, null, null, Response.ok(MockIsServer.packages("PkgD")));
		ScanReport r = scan(null);
		assertEquals(ScanStatus.SUCCESS, r.status(), r.errors().toString());
		try (IndexSnapshot s = store.openCurrent().get()) {
			// d1.d1 is a folder with the same short name as its parent
			assertEquals(Set.of("PkgD/d1:svc", "PkgD/d1.d1:nested", "PkgD/d1.d1:twin", "PkgD/d1.sub:deep",
					"PkgD/d1.sub:doc", "PkgD/d2:svc", "PkgD/d2:adapterSvc"), names(s));
			assertEquals(ArtifactType.SERVICE_ADAPTER,
					s.artifacts().get(new ArtifactId("s1", "PkgD", "d2:adapterSvc")).get().type());
			assertEquals(ArtifactType.DOCUMENT_TYPE,
					s.artifacts().get(new ArtifactId("s1", "PkgD", "d1.sub:doc")).get().type());
			assertEquals("d1.d1", s.artifacts().get(new ArtifactId("s1", "PkgD", "d1.d1:nested")).get().namespace());
		}
		assertTrue(server.requestLog().contains("GET /invoke/wm.server.ns/getNodeList?package=PkgD&interface=d1.d1"),
				server.requestLog().toString());
	}

	@Test
	void objectValuedAndClassNamedTypesStillGetWalked() throws Exception {
		server.override(PKG_LIST, null, null, Response.ok(MockIsServer.packages("Odd")));
		server.override(NODE_LIST, "Odd", "", Response.ok(listingOf(
				"{\"node_nsName\":\"f1\",\"node_type\":{\"name\":\"interface\"}}",
				"{\"node_nsName\":\"f2\",\"node_type\":\"com.wm.lang.ns.NSInterface\"}",
				"{\"node_nsName\":\"f3\"}")));
		for (String f : new String[] { "f1", "f2", "f3" }) {
			server.override(NODE_LIST, "Odd", f, Response.ok(listingOf(
					"{\"node_nsName\":\"" + f + ":leaf\",\"node_type\":\"com.wm.lang.ns.NSService\",\"svc_type\":\"flow\"}")));
		}
		ScanReport r = scan(null);
		assertEquals(ScanStatus.SUCCESS, r.status(), r.errors().toString());
		try (IndexSnapshot s = store.openCurrent().get()) {
			assertEquals(Set.of("Odd/f1:leaf", "Odd/f2:leaf", "Odd/f3:leaf"), names(s));
			assertEquals(ArtifactType.SERVICE_FLOW, s.artifacts().get(new ArtifactId("s1", "Odd", "f1:leaf")).get().type());
		}
	}

	@Test
	void siblingFoldersWithIdenticalListingsAreBothKept() throws Exception {
		server.override(PKG_LIST, null, null, Response.ok(MockIsServer.packages("Sib")));
		server.override(NODE_LIST, "Sib", "", Response.ok(listingOf("{\"name\":\"x\",\"nodeType\":\"interface\"}",
				"{\"name\":\"y\",\"nodeType\":\"interface\"}")));
		String same = listingOf("{\"name\":\"a\",\"nodeType\":\"service\",\"svcType\":\"flow\"}",
				"{\"name\":\"b\",\"nodeType\":\"service\",\"svcType\":\"flow\"}");
		server.override(NODE_LIST, "Sib", "x", Response.ok(same));
		server.override(NODE_LIST, "Sib", "y", Response.ok(same));
		ScanReport r = scan(null);
		assertEquals(ScanStatus.SUCCESS, r.status(), r.errors().toString());
		try (IndexSnapshot s = store.openCurrent().get()) {
			assertEquals(Set.of("Sib/x:a", "Sib/x:b", "Sib/y:a", "Sib/y:b"), names(s));
		}
	}

	@Test
	void serverThatOnlyKnowsTheShortFolderNameIsReachedByTheOneRetry() throws Exception {
		server.override(PKG_LIST, null, null, Response.ok(MockIsServer.packages("Alt")));
		String rootBody = listingOf(MockIsServer.folder("a"), MockIsServer.folder("z"));
		server.override(NODE_LIST, "Alt", "", Response.ok(rootBody));
		server.override(NODE_LIST, "Alt", "a", Response.ok(listingOf(MockIsServer.folder("a.b"), MockIsServer.folder("a.c"))));
		// the fully qualified spelling of the deep folder is ignored (root answered), the short one works
		server.override(NODE_LIST, "Alt", "a.b", Response.ok(rootBody));
		server.override(NODE_LIST, "Alt", "b", Response.ok(listingOf(MockIsServer.service("a.b:one"), MockIsServer.service("a.b:two"))));
		server.override(NODE_LIST, "Alt", "a.c", Response.ok(listingOf(MockIsServer.service("a.c:three"))));
		ScanReport r = scan(null);
		assertEquals(ScanStatus.SUCCESS, r.status(), r.errors().toString());
		try (IndexSnapshot s = store.openCurrent().get()) {
			assertEquals(Set.of("Alt/a.b:one", "Alt/a.b:two", "Alt/a.c:three"), names(s));
			assertEquals("a.b", s.artifacts().get(new ArtifactId("s1", "Alt", "a.b:one")).get().namespace());
		}
		assertTrue(server.requestLog().contains("GET /invoke/wm.server.ns/getNodeList?package=Alt&interface=b"));
	}

	@Test
	void packageInfoFallbackWhenTheWalkFindsNoItems() throws Exception {
		server.override(PKG_LIST, null, null, Response.ok(MockIsServer.packages("Fb")));
		server.override(NODE_LIST, "Fb", "", Response.ok(listingOf(MockIsServer.folder("a"), MockIsServer.folder("top"))));
		server.override(NODE_LIST, "Fb", "a", Response.ok("{\"nodeList\":[]}"));
		server.override(NODE_LIST, "Fb", "top", Response.ok("{\"nodeList\":[]}"));
		server.override(PKG_INFO, "Fb", null, Response.ok("{\"services\":[\"a.b:s1\",\"a.b.c:s2\",\"top:s3\"],\"version\":\"1.0\"}"));
		ScanReport r = scan(null);
		assertEquals(ScanStatus.PARTIAL, r.status(), r.errors().toString());
		assertEquals(3, r.totalArtifacts());
		assertTrue(r.packageResults().get(0).message().contains("package contents derived from packageInfo; "
				+ "document types and other non-service items may be missing"), r.packageResults().get(0).message());
		try (IndexSnapshot s = store.openCurrent().get()) {
			assertEquals(Set.of("Fb/a.b:s1", "Fb/a.b.c:s2", "Fb/top:s3"), names(s));
			ArtifactRecord rec = s.artifacts().get(new ArtifactId("s1", "Fb", "a.b.c:s2")).get();
			assertEquals("a.b.c", rec.namespace());
			assertEquals("s2", rec.name());
		}
		assertTrue(server.requestLog().contains("GET /invoke/wm.server.packages/packageInfo?package=Fb"));
	}

	@Test
	void unusablePackageInfoNeverFailsTheScan() throws Exception {
		server.override(PKG_LIST, null, null, Response.ok(MockIsServer.packages("Fb", "Ok")));
		server.override(NODE_LIST, "Fb", "", Response.ok(listingOf(MockIsServer.folder("a"))));
		server.override(NODE_LIST, "Fb", "a", Response.ok("{\"nodeList\":[]}"));
		server.override(NODE_LIST, "Ok", "", Response.ok(listingOf(MockIsServer.service("ok:s"))));
		server.override(PKG_INFO, "Fb", null, Response.status(404, "{\"$error\":\"no such service\"}"));
		ScanReport r = scan(null);
		assertNotEquals(ScanStatus.FAILED, r.status(), r.errors().toString());
		try (IndexSnapshot s = store.openCurrent().get()) {
			assertEquals(Set.of("Ok/ok:s"), names(s));
		}
		// a body without 'services' is a protocol problem of the fallback only
		server.override(PKG_INFO, "Fb", null, Response.ok("{\"unrelated\":1}"));
		assertNotEquals(ScanStatus.FAILED, scan(null).status());
	}

	@Test
	void fallbackNeverOverwritesWalkedItemsAndKeepsTheirTypes() throws Exception {
		server.override(PKG_LIST, null, null, Response.ok(MockIsServer.packages("Ign")));
		// server ignores 'interface': every listing is the root
		server.override(NODE_LIST, "Ign", null, Response.ok(listingOf(MockIsServer.folder("a"), MockIsServer.folder("b"),
				"{\"node_nsName\":\"a:svc\",\"node_type\":\"service\",\"svc_type\":\"java\"}")));
		server.override(PKG_INFO, "Ign", null, Response.ok("{\"services\":[\"a:svc\",\"b:other\"]}"));
		ScanReport r = scan(null);
		assertEquals(ScanStatus.PARTIAL, r.status());
		try (IndexSnapshot s = store.openCurrent().get()) {
			assertEquals(Set.of("Ign/a:svc", "Ign/b:other"), names(s));
			assertEquals(ArtifactType.SERVICE_JAVA, s.artifacts().get(new ArtifactId("s1", "Ign", "a:svc")).get().type());
			assertEquals(ArtifactType.SERVICE_OTHER, s.artifacts().get(new ArtifactId("s1", "Ign", "b:other")).get().type());
		}
	}

	// ---------------------------------------------------------------- trace

	@Test
	void scanProducesABoundedCredentialFreeTrace() throws Exception {
		server.override(PKG_LIST, null, null, Response.ok(MockIsServer.packages("PkgR")));
		assertEquals(ScanStatus.SUCCESS, scan(null).status());
		String trace = runner.lastTrace("s1").get();
		assertTrue(trace.contains("wm.server.packages:packageList"), trace);
		assertTrue(trace.contains("wm.server.ns:getNodeList?interface=acme.orders&package=PkgR -> HTTP 200"), trace);
		assertTrue(trace.contains("body: {\"nodeList\""), trace); // sampled
		assertTrue(trace.contains("mapped items=3 folders=0"), trace);
		assertNoSecrets(trace);
		assertTrue(trace.length() <= 220 * 1024);
	}

	@Test
	void failedScanStillHasATraceWithoutTheAuthorizationHeader() {
		ScanReport r = runner.run(server.profile("s1"), p -> "wrong-pw-X1".toCharArray(), store, CancellationToken.NONE,
				x -> {
				});
		assertEquals(ScanStatus.FAILED, r.status());
		String trace = runner.lastTrace("s1").get();
		assertTrue(trace.contains("HTTP 401"), trace);
		assertNoSecrets(trace);
		assertFalse(trace.contains("wrong-pw-X1"));
	}

	@Test
	void zeroItemListingsAndProtocolErrorsAreSampled() throws Exception {
		server.override(PKG_LIST, null, null, Response.ok(MockIsServer.packages("Z")));
		server.override(NODE_LIST, "Z", "", Response.ok("<html>Sign in</html>"));
		scan(null);
		String trace = runner.lastTrace("s1").get();
		assertTrue(trace.contains("body: <html>Sign in</html>"), trace);
		assertTrue(trace.contains("PROTOCOL") || trace.contains("not valid JSON"), trace);
	}

	static void assertNoSecrets(String trace) {
		String low = trace.toLowerCase();
		assertFalse(trace.contains(MockIsServer.PASSWORD), "password");
		String b64 = Base64.getEncoder().encodeToString(
				(MockIsServer.USER + ":" + MockIsServer.PASSWORD).getBytes(StandardCharsets.UTF_8));
		assertFalse(trace.contains(b64), "basic token");
		assertFalse(low.contains("authorization"), "authorization header text");
		assertFalse(low.contains("basic " + b64.substring(0, 6).toLowerCase()), "basic scheme");
	}
}
