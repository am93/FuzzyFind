package org.brlog.fuzzyfind.tests.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import org.brlog.fuzzyfind.connector.CancellationToken;
import org.brlog.fuzzyfind.connector.CredentialsProvider;
import org.brlog.fuzzyfind.connector.HttpInvokeConnectorFactory;
import org.brlog.fuzzyfind.connector.ReadOnlyServiceAllowlist;
import org.brlog.fuzzyfind.discovery.ArtifactDiscoverer;
import org.brlog.fuzzyfind.discovery.DiscoveryOptions;
import org.brlog.fuzzyfind.index.IndexSnapshot;
import org.brlog.fuzzyfind.model.ArtifactId;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.ArtifactType;
import org.brlog.fuzzyfind.model.PackageScanResult;
import org.brlog.fuzzyfind.model.ScanReport;
import org.brlog.fuzzyfind.model.ScanStatus;
import org.brlog.fuzzyfind.model.ServerProfile;
import org.brlog.fuzzyfind.scan.ScanRunner;
import org.brlog.fuzzyfind.tests.support.InMemoryIndexStore;
import org.brlog.fuzzyfind.tests.support.MockIsServer;
import org.brlog.fuzzyfind.tests.support.MockIsServer.Response;
import org.brlog.fuzzyfind.tests.support.SelfSigned;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Whole scan pipeline (HttpInvokeConnector -> ArtifactDiscoverer -> ScanRunner -> in-memory index store) against the
 * in-process MOCK server and invented ASSUMED_* fixtures. These are not tests against a real Integration Server.
 */
class ScanRunnerMockServerTest {
	private static final CredentialsProvider GOOD = p -> MockIsServer.PASSWORD.toCharArray();
	private static final String PKG_LIST = "wm.server.packages:packageList";
	private static final String NODE_LIST = "wm.server.ns:getNodeList";

	private MockIsServer server;
	private InMemoryIndexStore store;
	private final ScanRunner runner = new ScanRunner(new HttpInvokeConnectorFactory(),
			new ArtifactDiscoverer(DiscoveryOptions.defaults()));

	@BeforeEach
	void start() throws Exception {
		server = MockIsServer.http();
		store = new InMemoryIndexStore("s1");
	}

	@AfterEach
	void stop() {
		server.close();
	}

	private ServerProfile profile(String... excluded) {
		return server.profileBuilder("s1").excludedPackages(java.util.Arrays.asList(excluded)).build();
	}

	private ScanReport scan(ServerProfile p) {
		return scan(p, GOOD, CancellationToken.NONE);
	}

	private ScanReport scan(ServerProfile p, CredentialsProvider c, CancellationToken t) {
		return runner.run(p, c, store, t, x -> {
		});
	}

	private static Set<String> names(IndexSnapshot s) {
		Set<String> out = new HashSet<>();
		for (ArtifactRecord r : s.artifacts()) {
			out.add(r.id().packageName() + "/" + r.id().qualifiedName());
		}
		return out;
	}

	private static void assertNoSecrets(ScanReport r) {
		List<String> texts = new ArrayList<>(r.errors());
		for (PackageScanResult p : r.packageResults()) {
			texts.add(p.message());
		}
		texts.add(r.toString());
		for (String t : texts) {
			assertFalse(t.contains(MockIsServer.PASSWORD), t);
			assertFalse(t.toLowerCase().contains("authorization"), t);
			assertFalse(t.toLowerCase().contains("basic "), t);
		}
	}

	@Test
	void successfulScanOfFixtures() throws Exception {
		ScanReport r = scan(profile("PkgExcluded"));
		assertEquals(ScanStatus.SUCCESS, r.status(), r.errors().toString());
		assertEquals(2, r.packageResults().size());
		assertEquals(java.util.List.of("PkgOff"), r.skippedPackages()); // disabled: previous artifacts are kept
		assertEquals(java.util.List.of("PkgExcluded"), r.excludedPackages()); // excluded: dropped from the index
		assertEquals(1, store.commits);
		try (IndexSnapshot s = store.openCurrent().get()) {
			assertEquals(1, s.generation());
			assertEquals(12, s.artifacts().size(), names(s).toString()); // items only: folders are not indexed
			assertEquals(3, s.artifacts().packages().size()); // PkgExcluded is not in the index
			assertTrue(s.report().isPresent());
			ArtifactRecord trg = s.artifacts().get(new ArtifactId("s1", "PkgA", "pkga.util:orderTrigger")).get();
			assertEquals(ArtifactType.TRIGGER, trg.type());
			assertEquals("true", trg.extra().get("trigger.enabled"));
			ArtifactRecord conn = s.artifacts().get(new ArtifactId("s1", "PkgA", "pkga.util:dbConn")).get();
			assertEquals("enabled", conn.extra().get("connection.connectionState"));
			ArtifactRecord sched = s.artifacts().get(new ArtifactId("s1", "PkgA", "schedule:T1")).get();
			assertEquals(ArtifactType.SCHEDULE, sched.type());
			assertEquals("Creates an order",
					s.artifacts().get(new ArtifactId("s1", "PkgA", "pkga.orders:createOrder")).get().description());
			assertTrue(s.artifacts().get(new ArtifactId("s1", "PkgB", "pkgb.f:adapterSvc")).isPresent());
		}
		assertTrue(r.errors().stream().anyMatch(e -> e.contains("1 scheduled task")), r.errors().toString());
		assertNoSecrets(r);
		for (String line : server.requestLog()) {
			assertTrue(line.startsWith("GET /invoke/"), line);
			String[] seg = line.substring(4, line.contains("?") ? line.indexOf('?') : line.length()).split("/");
			assertTrue(ReadOnlyServiceAllowlist.isAllowed(seg[2] + ":" + seg[3]), line);
		}
		assertEquals(0, server.badAuthCount());
	}

	@Test
	void wrongPasswordFailsAndKeepsThePreviousIndex() {
		assertEquals(ScanStatus.SUCCESS, scan(profile("PkgExcluded")).status());
		ScanReport r = scan(profile("PkgExcluded"), p -> "nope-X1".toCharArray(), CancellationToken.NONE);
		assertEquals(ScanStatus.FAILED, r.status());
		assertTrue(r.errors().get(0).contains("AUTH"), r.errors().toString());
		assertEquals(1, store.currentGeneration());
		assertEquals(1, store.commits);
		assertEquals(1, store.aborts);
		assertNoSecrets(r);
		assertFalse(r.toString().contains("nope-X1"));
	}

	@Test
	void forbiddenPackageGivesPartialAndKeepsItsPreviousArtifacts() throws Exception {
		assertEquals(ScanStatus.SUCCESS, scan(profile("PkgExcluded")).status());
		server.override(NODE_LIST, "PkgB", "", Response.status(403, "{}"));
		ScanReport r = scan(profile("PkgExcluded"));
		assertEquals(ScanStatus.PARTIAL, r.status());
		PackageScanResult b = r.packageResults().stream().filter(p -> p.packageName().equals("PkgB")).findFirst().get();
		assertEquals(ScanStatus.FAILED, b.status());
		assertTrue(b.message().contains("kept 3"), b.message());
		assertEquals(2, store.commits);
		try (IndexSnapshot s = store.openCurrent().get()) {
			assertEquals(2, s.generation());
			assertEquals(12, s.artifacts().size());
			assertTrue(s.artifacts().get(new ArtifactId("s1", "PkgB", "pkgb.f:customerDoc")).isPresent());
		}
	}

	@Test
	void forbiddenSubfolderKeepsItsPreviousSubtree() throws Exception {
		assertEquals(ScanStatus.SUCCESS, scan(profile("PkgExcluded")).status());
		server.override(NODE_LIST, "PkgA", "pkga.orders", Response.status(403, "{}"));
		ScanReport r = scan(profile("PkgExcluded"));
		assertEquals(ScanStatus.PARTIAL, r.status());
		try (IndexSnapshot s = store.openCurrent().get()) {
			assertTrue(s.artifacts().get(new ArtifactId("s1", "PkgA", "pkga.orders.sub:deepService")).isPresent());
			assertTrue(s.artifacts().get(new ArtifactId("s1", "PkgA", "pkga.orders:createOrder")).isPresent());
			assertEquals(12, s.artifacts().size());
		}
	}

	@Test
	void serverTimeoutOnOnePackageIsPartial() {
		server.override(NODE_LIST, "PkgB", "", Response.delayed("{\"nodeList\":[]}", 3000));
		ServerProfile p = server.profileBuilder("s1").readTimeoutMillis(400).excludedPackages(List.of("PkgExcluded"))
				.build();
		ScanReport r = scan(p);
		assertEquals(ScanStatus.PARTIAL, r.status());
		PackageScanResult b = r.packageResults().stream().filter(x -> x.packageName().equals("PkgB")).findFirst().get();
		assertEquals(ScanStatus.FAILED, b.status());
		assertTrue(b.message().contains("TIMEOUT"), b.message());
	}

	@Test
	void malformedPackageListFailsWithoutCommit() {
		server.override(PKG_LIST, null, null, Response.ok("{\"packages\":[{\"name\":\"x\""));
		ScanReport r = scan(profile());
		assertEquals(ScanStatus.FAILED, r.status());
		assertEquals(0, store.commits);
		assertEquals(1, store.aborts);
		assertTrue(r.errors().get(0).contains("PROTOCOL"), r.errors().toString());
	}

	@Test
	void largePackageListAndLargeFolder() throws Exception {
		String[] names = new String[300];
		for (int i = 0; i < names.length; i++) {
			names[i] = "Pkg" + i;
		}
		server.override(PKG_LIST, null, null, Response.ok(MockIsServer.packages(names)));
		String[] items = new String[3000];
		for (int i = 0; i < items.length; i++) {
			items[i] = MockIsServer.service("big:svc" + i, "service number " + i);
		}
		server.override(NODE_LIST, "Pkg7", "", Response.ok(MockIsServer.nodeList(items)));
		ScanReport r = scan(profile());
		assertEquals(ScanStatus.SUCCESS, r.status(), r.errors().toString());
		assertEquals(300, r.packageResults().size());
		assertEquals(3000, r.totalArtifacts());
		try (IndexSnapshot s = store.openCurrent().get()) {
			assertEquals(3000, s.artifacts().size());
			assertEquals(300, s.artifacts().packages().size());
		}
	}

	@Test
	void deeplyNestedFolders() throws Exception {
		server.override(PKG_LIST, null, null, Response.ok(MockIsServer.packages("Deep")));
		String q = "";
		String ns = "";
		for (int i = 0; i < 12; i++) {
			q = q.isEmpty() ? "d" : q + ".d";
			server.override(NODE_LIST, "Deep", ns, Response.ok(MockIsServer.nodeList(MockIsServer.folder(q))));
			ns = q;
		}
		server.override(NODE_LIST, "Deep", ns, Response.ok(MockIsServer.nodeList(MockIsServer.service(ns + ":leaf"))));
		ScanReport r = scan(profile());
		assertEquals(ScanStatus.SUCCESS, r.status(), r.errors().toString());
		try (IndexSnapshot s = store.openCurrent().get()) {
			assertEquals(1, s.artifacts().size()); // 12 folders are walked but not indexed
			ArtifactRecord leaf = s.artifacts().get(new ArtifactId("s1", "Deep", ns + ":leaf")).get();
			assertEquals(ns, leaf.namespace());
		}
	}

	@Test
	void cancelledScanNeverReplacesTheCurrentIndex() {
		assertEquals(ScanStatus.SUCCESS, scan(profile("PkgExcluded")).status());
		AtomicBoolean cancel = new AtomicBoolean();
		ScanReport r = runner.run(profile("PkgExcluded"), GOOD, store, cancel::get, p -> {
			if (!p.currentPackage().isEmpty()) {
				cancel.set(true);
			}
		});
		assertEquals(ScanStatus.CANCELLED, r.status());
		assertEquals(1, store.commits);
		assertEquals(1, store.currentGeneration());
		assertEquals(1, store.aborts);
	}

	@Test
	void reconcilesNewChangedDeletedAndRenamedArtifactsAcrossTwoScans() throws Exception {
		server.override(PKG_LIST, null, null, Response.ok(MockIsServer.packages("PkgA")));
		server.override(NODE_LIST, "PkgA", "", Response.ok(MockIsServer.nodeList(MockIsServer.folder("a"))));
		server.override(NODE_LIST, "PkgA", "a", Response.ok(MockIsServer.nodeList(
				MockIsServer.service("a:keep", "same"), MockIsServer.service("a:change", "old text"),
				MockIsServer.service("a:gone", "x"), MockIsServer.service("a:oldName", "y"))));
		ScanReport r1 = scan(profile());
		assertEquals(ScanStatus.SUCCESS, r1.status());
		IndexSnapshot first = store.openCurrent().get();
		assertEquals(4, first.artifacts().size());

		server.override(NODE_LIST, "PkgA", "a", Response.ok(MockIsServer.nodeList(
				MockIsServer.service("a:keep", "same"), MockIsServer.service("a:change", "new text"),
				MockIsServer.service("a:newName", "y"), MockIsServer.service("a:added", "z"))));
		ScanReport r2 = scan(profile());
		assertEquals(ScanStatus.SUCCESS, r2.status());
		try (IndexSnapshot second = store.openCurrent().get()) {
			assertEquals(2, second.generation());
			assertEquals(Set.of("PkgA/a:keep", "PkgA/a:change", "PkgA/a:newName", "PkgA/a:added"), names(second));
			assertEquals("new text", second.artifacts().get(new ArtifactId("s1", "PkgA", "a:change")).get().description());
			assertFalse(second.artifacts().get(new ArtifactId("s1", "PkgA", "a:gone")).isPresent());
			assertFalse(second.artifacts().get(new ArtifactId("s1", "PkgA", "a:oldName")).isPresent());
			// a reader holding generation 1 still sees the old state
			assertEquals(1, first.generation());
			assertEquals("old text", first.artifacts().get(new ArtifactId("s1", "PkgA", "a:change")).get().description());
			assertTrue(first.artifacts().get(new ArtifactId("s1", "PkgA", "a:gone")).isPresent());
		}
		first.close();
	}

	@Test
	void httpsWithUntrustedCertificateFailsAsTlsAndCommitsNothing() throws Exception {
		SelfSigned cert = SelfSigned.create();
		assertNotNull(cert, "keytool not found in java.home");
		try (MockIsServer tls = MockIsServer.https(cert.serverContext)) {
			ScanReport r = runner.run(tls.profile("s1"), GOOD, store, CancellationToken.NONE, x -> {
			});
			assertEquals(ScanStatus.FAILED, r.status());
			assertTrue(r.errors().get(0).contains("TLS"), r.errors().toString());
			assertEquals(0, store.commits);
			assertTrue(tls.requestLog().isEmpty());
			assertNoSecrets(r);
		}
	}

	@Test
	void unreachableServerFails() {
		int port = server.port();
		server.close();
		ServerProfile p = ServerProfile.builder().id("s1").name("x").host("127.0.0.1").port(port).username("u")
				.connectTimeoutMillis(1000).build();
		ScanReport r = scan(p);
		assertEquals(ScanStatus.FAILED, r.status());
		assertEquals(0, store.commits);
	}

	@Test
	void serverIgnoringTheInterfaceParameterDoesNotInventNestedFolders() throws Exception {
		server.override(PKG_LIST, null, null, Response.ok(MockIsServer.packages("Ign")));
		// the same answer for EVERY listing, whatever 'interface' says
		server.override(NODE_LIST, "Ign", null, Response.ok(MockIsServer.nodeList(MockIsServer.folder("a"),
				MockIsServer.folder("b"), MockIsServer.service("a:svc"))));
		ScanReport r = scan(profile());
		assertEquals(ScanStatus.PARTIAL, r.status(), r.errors().toString());
		try (IndexSnapshot s = store.openCurrent().get()) {
			assertEquals(Set.of("Ign/a:svc"), names(s));
		}
		long listings = server.requestLog().stream().filter(l -> l.contains("getNodeList")).count();
		assertTrue(listings <= 3, "one root listing plus one per folder, not a deep walk: " + listings);
		assertTrue(r.packageResults().get(0).message().contains("identical to its parent"),
				r.packageResults().get(0).message());
	}

	@Test
	void proxyLoginPageInsteadOfAListingNeverReplacesAGoodIndex() throws Exception {
		assertEquals(ScanStatus.SUCCESS, scan(profile("PkgExcluded")).status());
		server.override(NODE_LIST, null, null, Response.ok("<html><title>Sign in</title></html>"));
		ScanReport r = scan(profile("PkgExcluded"));
		assertEquals(ScanStatus.FAILED, r.status());
		assertEquals(1, store.commits);
		server.override(NODE_LIST, null, null, Response.ok("{\"message\":\"session expired\"}"));
		assertEquals(ScanStatus.FAILED, scan(profile("PkgExcluded")).status());
		assertEquals(1, store.commits);
		assertEquals(12, store.openCurrent().get().artifacts().size());
	}
}
