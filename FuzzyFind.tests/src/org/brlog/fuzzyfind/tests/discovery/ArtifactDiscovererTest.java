package org.brlog.fuzzyfind.tests.discovery;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import org.brlog.fuzzyfind.connector.ConnectorException;
import org.brlog.fuzzyfind.connector.ConnectorException.ErrorKind;
import org.brlog.fuzzyfind.connector.CancellationToken;
import org.brlog.fuzzyfind.connector.ScheduledTask;
import org.brlog.fuzzyfind.discovery.ArtifactDiscoverer;
import org.brlog.fuzzyfind.discovery.DiscoveryListener;
import org.brlog.fuzzyfind.discovery.DiscoveryOptions;
import org.brlog.fuzzyfind.discovery.DiscoveryResult;
import org.brlog.fuzzyfind.discovery.PackageOutcome;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.ArtifactType;
import org.brlog.fuzzyfind.model.PackageInfo;
import org.brlog.fuzzyfind.model.ScanStatus;
import org.brlog.fuzzyfind.model.ServerProfile;
import org.brlog.fuzzyfind.tests.support.FakeConnector;
import org.junit.jupiter.api.Test;

class ArtifactDiscovererTest {
	private static final class Collector implements DiscoveryListener {
		final List<String> skipped = new ArrayList<>();
		final List<String> excluded = new ArrayList<>();
		final List<PackageOutcome> outcomes = new ArrayList<>();

		@Override
		public void packageSkipped(PackageInfo info, String reason) {
			skipped.add(info.name() + ":" + reason);
		}

		@Override
		public void packageExcluded(PackageInfo info, String reason) {
			excluded.add(info.name() + ":" + reason);
		}

		@Override
		public void packageFinished(PackageOutcome o) {
			outcomes.add(o);
		}

		PackageOutcome of(String pkg) {
			return outcomes.stream().filter(o -> o.info().name().equals(pkg)).findFirst().get();
		}
	}

	private static ServerProfile profile(String... excluded) {
		return ServerProfile.builder().id("p").name("n").host("h").excludedPackages(java.util.Arrays.asList(excluded))
				.build();
	}

	private static DiscoveryResult run(FakeConnector c, Collector col, ServerProfile p, CancellationToken t,
			DiscoveryOptions o) {
		return new ArtifactDiscoverer(o).discover(c, p, t, col);
	}

	private static DiscoveryResult run(FakeConnector c, Collector col) {
		return run(c, col, profile(), CancellationToken.NONE, DiscoveryOptions.defaults());
	}

	@Test
	void excludedAndDisabledPackagesAreSkippedNotScanned() {
		FakeConnector c = new FakeConnector("p").pkg("A").pkg("Ex").disabledPkg("Off");
		Collector col = new Collector();
		DiscoveryResult r = run(c, col, profile("Ex"), CancellationToken.NONE, DiscoveryOptions.defaults());
		assertEquals(ScanStatus.SUCCESS, r.status());
		assertEquals(List.of("Off"), r.skippedPackages());
		assertEquals(List.of("Ex"), r.excludedPackages());
		assertEquals(List.of("Ex:excluded by profile"), col.excluded);
		assertEquals(1, col.skipped.size());
		assertEquals(1, r.packageResults().size());
		assertTrue(c.calls.stream().allMatch(s -> s.startsWith("A|")));
		assertEquals(3, r.packages().size());
	}

	@Test
	void recursesNestedFoldersToTheLeavesAndIndexesItemsOnly() {
		FakeConnector c = new FakeConnector("p").pkg("A");
		c.child("A", "", "a", ArtifactType.FOLDER);
		c.child("A", "a", "a.b", ArtifactType.FOLDER);
		c.child("A", "a.b", "a.b.c", ArtifactType.FOLDER);
		c.child("A", "a.b.c", "a.b.c:svc", ArtifactType.SERVICE_FLOW);
		c.child("A", "a", "a:top", ArtifactType.DOCUMENT_TYPE);
		Collector col = new Collector();
		DiscoveryResult r = run(c, col);
		assertEquals(ScanStatus.SUCCESS, r.status());
		assertEquals(2, col.of("A").records().size()); // folders are walked, not recorded
		assertTrue(col.of("A").records().stream().noneMatch(x -> x.type().equals(ArtifactType.FOLDER)));
		assertEquals(4, c.calls.size());
	}

	@Test
	void cycleInFolderListingsTerminates() {
		FakeConnector c = new FakeConnector("p").pkg("A");
		c.child("A", "", "a", ArtifactType.FOLDER);
		c.child("A", "a", "a", ArtifactType.FOLDER); // lists itself
		c.child("A", "a", "a.b", ArtifactType.FOLDER);
		c.child("A", "a.b", "a", ArtifactType.FOLDER); // lists its ancestor
		c.child("A", "a.b", "a.b:x", ArtifactType.SERVICE_FLOW);
		Collector col = new Collector();
		DiscoveryResult r = run(c, col);
		assertEquals(ScanStatus.SUCCESS, r.status());
		assertEquals(1, col.of("A").records().size());
		assertTrue(c.calls.size() < 10);
	}

	@Test
	void depthLimitGivesPartial() {
		FakeConnector c = new FakeConnector("p").pkg("A");
		String ns = "";
		String q = "";
		for (int i = 0; i < 10; i++) {
			q = q.isEmpty() ? "f" : q + ".f";
			c.child("A", ns, q, ArtifactType.FOLDER);
			ns = q;
		}
		Collector col = new Collector();
		DiscoveryResult r = run(c, col, profile(), CancellationToken.NONE, new DiscoveryOptions(3, 1000, 25, 3, false));
		assertEquals(ScanStatus.PARTIAL, r.status());
		assertFalse(col.of("A").skippedNamespaces().isEmpty());
	}

	@Test
	void artifactLimitGivesPartial() {
		FakeConnector c = new FakeConnector("p").pkg("A");
		for (int i = 0; i < 50; i++) {
			c.child("A", "", "ns:s" + i, ArtifactType.SERVICE_FLOW);
		}
		Collector col = new Collector();
		DiscoveryResult r = run(c, col, profile(), CancellationToken.NONE, new DiscoveryOptions(10, 20, 25, 3, false));
		assertEquals(ScanStatus.PARTIAL, r.status());
		assertEquals(20, col.of("A").records().size());
	}

	@Test
	void unreadableFolderIsSkippedAndPackageIsPartial() {
		FakeConnector c = new FakeConnector("p").pkg("A").pkg("B");
		c.child("A", "", "ok", ArtifactType.FOLDER).child("A", "", "secret", ArtifactType.FOLDER);
		c.child("A", "ok", "ok:s", ArtifactType.SERVICE_FLOW);
		c.fail("A", "secret", new ConnectorException(ErrorKind.FORBIDDEN, "no"));
		c.child("B", "", "b:x", ArtifactType.SERVICE_FLOW);
		Collector col = new Collector();
		DiscoveryResult r = run(c, col);
		assertEquals(ScanStatus.PARTIAL, r.status());
		assertEquals(ScanStatus.PARTIAL, col.of("A").status());
		assertEquals(List.of("secret"), col.of("A").skippedNamespaces());
		assertEquals(1, col.of("A").records().size());
		assertEquals(ScanStatus.SUCCESS, col.of("B").status());
	}

	@Test
	void forbiddenPackageRootFailsOnlyThatPackage() {
		FakeConnector c = new FakeConnector("p").pkg("A").pkg("B");
		c.fail("A", "", new ConnectorException(ErrorKind.FORBIDDEN, "denied"));
		c.child("B", "", "b:x", ArtifactType.SERVICE_FLOW);
		Collector col = new Collector();
		DiscoveryResult r = run(c, col);
		assertEquals(ScanStatus.PARTIAL, r.status());
		assertEquals(ScanStatus.FAILED, col.of("A").status());
		assertEquals(ErrorKind.FORBIDDEN, col.of("A").errorKind());
		assertEquals(1, col.of("B").records().size());
	}

	@Test
	void everyPackageFailingIsFailed() {
		FakeConnector c = new FakeConnector("p").pkg("A").pkg("B");
		c.fail("A", "", new ConnectorException(ErrorKind.FORBIDDEN, "denied"));
		c.fail("B", "", new ConnectorException(ErrorKind.TIMEOUT, "slow"));
		assertEquals(ScanStatus.FAILED, run(c, new Collector()).status());
	}

	@Test
	void authFailureOnFirstCallAbortsAsFailed() {
		FakeConnector c = new FakeConnector("p").pkg("A");
		c.listPackagesError = new ConnectorException(ErrorKind.AUTH, "bad credentials");
		DiscoveryResult r = run(c, new Collector());
		assertEquals(ScanStatus.FAILED, r.status());
		assertTrue(r.errors().get(0).contains("AUTH"));
	}

	@Test
	void authOrTlsDuringScanAbortsTheWholeScan() {
		for (ErrorKind k : new ErrorKind[] { ErrorKind.AUTH, ErrorKind.TLS }) {
			FakeConnector c = new FakeConnector("p").pkg("A").pkg("B");
			c.fail("A", "", new ConnectorException(k, "x"));
			Collector col = new Collector();
			DiscoveryResult r = run(c, col);
			assertEquals(ScanStatus.FAILED, r.status());
			assertTrue(c.calls.stream().noneMatch(s -> s.startsWith("B|")), "B must not be scanned after " + k);
		}
	}

	@Test
	void consecutiveNetworkFailuresAbortIsolatedOnesDoNot() {
		FakeConnector c = new FakeConnector("p").pkg("A").pkg("B").pkg("C").pkg("D").pkg("E");
		for (String p : new String[] { "A", "B", "C" }) {
			c.fail(p, "", new ConnectorException(ErrorKind.NETWORK, "down"));
		}
		DiscoveryResult r = run(c, new Collector());
		assertEquals(ScanStatus.FAILED, r.status());
		assertTrue(c.calls.stream().noneMatch(s -> s.startsWith("D|")));

		FakeConnector c2 = new FakeConnector("p").pkg("A").pkg("B").pkg("C");
		c2.fail("A", "", new ConnectorException(ErrorKind.NETWORK, "blip"));
		c2.child("B", "", "b:x", ArtifactType.SERVICE_FLOW);
		c2.child("C", "", "c:x", ArtifactType.SERVICE_FLOW);
		assertEquals(ScanStatus.PARTIAL, run(c2, new Collector()).status());
	}

	@Test
	void emptyPackageListIsFailedButAllExcludedIsSuccess() {
		assertEquals(ScanStatus.FAILED, run(new FakeConnector("p"), new Collector()).status());
		FakeConnector c = new FakeConnector("p").pkg("A");
		DiscoveryResult r = run(c, new Collector(), profile("A"), CancellationToken.NONE, DiscoveryOptions.defaults());
		assertEquals(ScanStatus.SUCCESS, r.status());
	}

	@Test
	void enrichmentFailureIsNonFatalAndReported() {
		FakeConnector c = new FakeConnector("p").pkg("A");
		c.child("A", "", "a:s", ArtifactType.SERVICE_FLOW);
		c.triggersError = new ConnectorException(ErrorKind.UNSUPPORTED, "not found");
		c.tasksError = new ConnectorException(ErrorKind.FORBIDDEN, "no");
		c.connectionsError = new ConnectorException(ErrorKind.TIMEOUT, "slow");
		Collector col = new Collector();
		DiscoveryResult r = run(c, col);
		assertEquals(ScanStatus.SUCCESS, r.status());
		assertEquals(3, r.errors().stream().filter(s -> s.startsWith("Unavailable (not indexed)")).count());
		assertEquals(1, col.of("A").records().size());
	}

	@Test
	void enrichmentMergesTriggerStateAndAttributesSchedulesOnce() {
		FakeConnector c = new FakeConnector("p").pkg("A").pkg("B");
		c.child("A", "", "a:trg", ArtifactType.TRIGGER);
		c.child("A", "", "a:svc", ArtifactType.SERVICE_FLOW);
		c.child("B", "", "b:other", ArtifactType.SERVICE_FLOW);
		Map<String, String> st = new HashMap<>();
		st.put("trigger.enabled", "true");
		c.triggers = Collections.singletonMap("a:trg", st);
		c.tasks = List.of(new ScheduledTask("T1", "a:svc", "repeat", "nightly", "active"),
				new ScheduledTask("T2", "nowhere:gone", "once", "", ""));
		Collector col = new Collector();
		DiscoveryResult r = run(c, col);
		assertEquals(ScanStatus.SUCCESS, r.status());
		ArtifactRecord trg = col.of("A").records().stream().filter(x -> x.type().equals(ArtifactType.TRIGGER)).findFirst()
				.get();
		assertEquals("true", trg.extra().get("trigger.enabled"));
		List<ArtifactRecord> sched = col.of("A").records().stream().filter(x -> x.type().equals(ArtifactType.SCHEDULE))
				.toList();
		assertEquals(1, sched.size());
		assertEquals("T1", sched.get(0).extra().get("oid"));
		assertTrue(col.of("B").records().stream().noneMatch(x -> x.type().equals(ArtifactType.SCHEDULE)));
		assertTrue(r.errors().stream().anyMatch(s -> s.contains("1 scheduled task")));
	}

	@Test
	void cancellationStopsAfterCurrentFolderWithCancelledStatus() {
		FakeConnector c = new FakeConnector("p").pkg("A").pkg("B");
		AtomicBoolean cancelled = new AtomicBoolean();
		c.onList = (p, ns) -> cancelled.set(true);
		Collector col = new Collector();
		DiscoveryResult r = run(c, col, profile(), cancelled::get, DiscoveryOptions.defaults());
		assertEquals(ScanStatus.CANCELLED, r.status());
		assertTrue(c.calls.stream().noneMatch(s -> s.startsWith("B|")));
	}

	@Test
	void largePackageList() {
		FakeConnector c = new FakeConnector("p");
		for (int i = 0; i < 400; i++) {
			c.pkg("Pkg" + i);
			c.child("Pkg" + i, "", "n" + i + ":s", ArtifactType.SERVICE_FLOW);
		}
		Collector col = new Collector();
		DiscoveryResult r = run(c, col);
		assertEquals(ScanStatus.SUCCESS, r.status());
		assertEquals(400, r.packageResults().size());
		assertEquals(400, col.outcomes.stream().mapToInt(o -> o.records().size()).sum());
	}
}
