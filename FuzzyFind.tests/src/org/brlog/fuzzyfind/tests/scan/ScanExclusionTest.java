package org.brlog.fuzzyfind.tests.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.brlog.fuzzyfind.connector.CancellationToken;
import org.brlog.fuzzyfind.connector.HttpInvokeConnectorFactory;
import org.brlog.fuzzyfind.discovery.ArtifactDiscoverer;
import org.brlog.fuzzyfind.discovery.DiscoveryOptions;
import org.brlog.fuzzyfind.exclusion.ExclusionEntry;
import org.brlog.fuzzyfind.index.FileIndexStore;
import org.brlog.fuzzyfind.index.IndexSnapshot;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.ArtifactType;
import org.brlog.fuzzyfind.model.PackageScanResult;
import org.brlog.fuzzyfind.model.ScanReport;
import org.brlog.fuzzyfind.model.ScanStatus;
import org.brlog.fuzzyfind.model.ServerProfile;
import org.brlog.fuzzyfind.scan.ScanRunner;
import org.brlog.fuzzyfind.tests.support.FakeConnector;
import org.brlog.fuzzyfind.tests.support.MockIsServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Global regex exclusions end to end: ScanRunner + ArtifactDiscoverer + the REAL FileIndexStore. Excluded packages get no
 * request, leave the index (their old artifacts are DROPPED) and are reported apart from disabled packages, whose
 * artifacts are still carried over.
 */
class ScanExclusionTest {
	private static final String P = "11111111-2222-3333-4444-555555555555";

	@TempDir
	Path root;

	private static ServerProfile profile(String... explicitlyExcluded) {
		return ServerProfile.builder().id(P).name("n").host("h1").username("u")
				.excludedPackages(java.util.Arrays.asList(explicitlyExcluded)).build();
	}

	private ScanReport scan(FakeConnector c, ServerProfile p, String... regexes) {
		List<ExclusionEntry> entries = java.util.Arrays.stream(regexes).map(ExclusionEntry::enabled).toList();
		return new ScanRunner((profile, creds) -> c, new ArtifactDiscoverer(DiscoveryOptions.defaults().withEnrichment(false)),
				() -> entries).run(p, pr -> new char[0], new FileIndexStore(root, P), CancellationToken.NONE, x -> {
				});
	}

	private IndexSnapshot current() throws Exception {
		return new FileIndexStore(root, P).openCurrent().get();
	}

	private static Set<String> packagesOf(IndexSnapshot s) {
		Set<String> out = new TreeSet<>();
		for (ArtifactRecord r : s.artifacts()) {
			out.add(r.id().packageName());
		}
		return out;
	}

	private static FakeConnector world(int perPackage, String... pkgs) {
		FakeConnector c = new FakeConnector(P);
		for (String p : pkgs) {
			c.pkg(p);
			for (int i = 0; i < perPackage; i++) {
				c.child(p, "", p.toLowerCase() + ":s" + i, ArtifactType.SERVICE_FLOW);
			}
		}
		return c;
	}

	@Test
	void excludedPackagesGetNoRequestAndOldArtifactsAreDropped() throws Exception {
		assertEquals(ScanStatus.SUCCESS, scan(world(3, "PkgA", "WmRoot", "WmTest", "MyTest"), profile()).status());
		assertEquals(Set.of("PkgA", "WmRoot", "WmTest", "MyTest"), packagesOf(current()));

		FakeConnector c = world(3, "PkgA", "WmRoot", "WmTest", "MyTest");
		ScanReport r = scan(c, profile(), "Wm.*", ".*Test");
		assertEquals(ScanStatus.SUCCESS, r.status(), r.errors().toString());
		assertTrue(c.calls.stream().allMatch(s -> s.startsWith("PkgA|")), c.calls.toString()); // NO request for others
		assertEquals(List.of("WmRoot", "WmTest", "MyTest"), r.excludedPackages());
		assertTrue(r.skippedPackages().isEmpty());
		assertEquals(1, r.packageResults().size());
		IndexSnapshot s = current();
		assertEquals(Set.of("PkgA"), packagesOf(s)); // old artifacts of the excluded packages are gone
		assertEquals(Set.of("PkgA"), new TreeSet<>(s.artifacts().packages().stream().map(p -> p.name()).toList()));
		assertEquals(List.of("WmRoot", "WmTest", "MyTest"), s.report().get().excludedPackages()); // survives the file
		assertEquals(3, s.artifacts().size());
	}

	@Test
	void profileExplicitExclusionAlsoDropsOldArtifactsNow() throws Exception {
		assertEquals(ScanStatus.SUCCESS, scan(world(2, "PkgA", "PkgB"), profile()).status());
		ScanReport r = scan(world(2, "PkgA", "PkgB"), profile("PkgB"));
		assertEquals(ScanStatus.SUCCESS, r.status(), r.errors().toString());
		assertEquals(List.of("PkgB"), r.excludedPackages());
		assertEquals(Set.of("PkgA"), packagesOf(current()));
	}

	@Test
	void disabledAndFailedPackagesStillCarryOver() throws Exception {
		FakeConnector c1 = world(2, "PkgA", "PkgOff", "PkgBad", "WmRoot");
		assertEquals(ScanStatus.SUCCESS, scan(c1, profile()).status());

		FakeConnector c2 = new FakeConnector(P).pkg("PkgA").disabledPkg("PkgOff").pkg("PkgBad").pkg("WmRoot");
		c2.child("PkgA", "", "pkga:s0", ArtifactType.SERVICE_FLOW);
		c2.fail("PkgBad", "", new org.brlog.fuzzyfind.connector.ConnectorException(
				org.brlog.fuzzyfind.connector.ConnectorException.ErrorKind.FORBIDDEN, "no"));
		ScanReport r = scan(c2, profile(), "Wm.*");
		assertEquals(ScanStatus.PARTIAL, r.status());
		assertEquals(List.of("PkgOff"), r.skippedPackages());
		assertEquals(List.of("WmRoot"), r.excludedPackages());
		IndexSnapshot s = current();
		assertEquals(Set.of("PkgA", "PkgOff", "PkgBad"), packagesOf(s)); // disabled + failed kept, excluded dropped
		assertEquals(5, s.artifacts().size()); // PkgOff 2 + PkgBad 2 + PkgA 1
	}

	@Test
	void dropGuardIsComputedOnNonExcludedPackagesOnly() throws Exception {
		// previous: Keep 150 + Gone 400 = 550. Excluding Gone leaves 150 written; 150*2 < 550 would wrongly trip the guard.
		FakeConnector c1 = world(150, "Keep");
		c1.pkg("Gone");
		for (int i = 0; i < 400; i++) {
			c1.child("Gone", "", "gone:s" + i, ArtifactType.SERVICE_FLOW);
		}
		assertEquals(ScanStatus.SUCCESS, scan(c1, profile()).status());
		assertEquals(550, current().artifacts().size());

		FakeConnector c2 = world(150, "Keep");
		c2.pkg("Gone");
		ScanReport r = scan(c2, profile(), "Gone");
		assertEquals(ScanStatus.SUCCESS, r.status(), r.errors().toString());
		assertTrue(r.errors().isEmpty(), r.errors().toString());
		assertEquals(150, current().artifacts().size());
		assertTrue(c2.calls.stream().noneMatch(x -> x.startsWith("Gone|")), c2.calls.toString());

		// the guard still works for the packages that are scanned: Keep collapses from 150 to 10
		FakeConnector c3 = world(10, "Keep");
		c3.pkg("Gone");
		ScanReport r3 = scan(c3, profile(), "Gone");
		assertEquals(ScanStatus.PARTIAL, r3.status());
		assertTrue(r3.errors().stream().anyMatch(e -> e.contains("dropped from 150 to")), r3.errors().toString());
		assertEquals(150, current().artifacts().size());
	}

	@Test
	void excludingEverythingIsNotAReadNothingProblemButIsExplained() throws Exception {
		assertEquals(ScanStatus.SUCCESS, scan(world(150, "PkgA", "PkgB"), profile()).status());
		ScanReport r = scan(world(150, "PkgA", "PkgB"), profile(), ".*");
		assertEquals(ScanStatus.SUCCESS, r.status(), r.errors().toString());
		assertFalse(r.errors().stream().anyMatch(e -> e.contains("no artifacts at all") || e.contains("dropped from")),
				r.errors().toString());
		assertTrue(r.errors().stream().anyMatch(e -> e.contains("All 2 packages are excluded")), r.errors().toString());
		assertEquals(0, current().artifacts().size());
		assertEquals(List.of("PkgA", "PkgB"), r.excludedPackages());
	}

	@Test
	void excludedPackageWithoutAnyPreviousIndexAndNoRegexBehavesLikeBefore() throws Exception {
		ScanReport r = scan(world(2, "PkgA"), profile());
		assertEquals(ScanStatus.SUCCESS, r.status());
		assertTrue(r.excludedPackages().isEmpty());
		assertEquals(0, current().report().get().excludedPackages().size());
	}

	@Test
	void catastrophicPatternIsReportedAndTheScanStillWorks() throws Exception {
		FakeConnector c = world(2, "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaX", "PkgA");
		ScanReport r = scan(c, profile(), "((a+)+)+$");
		assertEquals(ScanStatus.SUCCESS, r.status(), r.errors().toString());
		assertTrue(r.errors().stream().anyMatch(e -> e.contains("((a+)+)+$") && e.contains("took too long")),
				r.errors().toString());
		assertTrue(r.excludedPackages().isEmpty()); // timed out = no match = scanned
		assertEquals(2, r.packageResults().size());
	}

	@Test
	void invalidStoredPatternIsReportedAsAWarningNotAnException() throws Exception {
		ScanReport r = scan(world(2, "PkgA", "WmRoot"), profile(), "(unclosed", "Wm.*");
		assertEquals(ScanStatus.SUCCESS, r.status(), r.errors().toString());
		assertEquals(List.of("WmRoot"), r.excludedPackages());
		assertTrue(r.errors().stream().anyMatch(e -> e.contains("(unclosed") && e.contains("ignored")), r.errors().toString());
	}

	@Test
	void mockServerNeverSeesARequestForAnExcludedPackage() throws Exception {
		try (MockIsServer server = MockIsServer.http()) {
			server.override("wm.server.packages:packageList", null, null,
					org.brlog.fuzzyfind.tests.support.MockIsServer.Response.ok(MockIsServer.packages("PkgA", "WmRoot", "PkgSecret")));
			server.override("wm.server.ns:getNodeList", "PkgA", "",
					MockIsServer.Response.ok(MockIsServer.nodeList(MockIsServer.service("pkga:svc"))));
			ScanRunner runner = new ScanRunner(new HttpInvokeConnectorFactory(),
					new ArtifactDiscoverer(DiscoveryOptions.defaults().withEnrichment(false)),
					() -> List.of(ExclusionEntry.enabled("Wm.*"), ExclusionEntry.enabled(".*Secret")));
			ServerProfile p = server.profileBuilder("s1").build();
			FileIndexStore store = new FileIndexStore(root, "s1");
			ScanReport r = runner.run(p, pr -> MockIsServer.PASSWORD.toCharArray(), store, CancellationToken.NONE, x -> {
			});
			assertEquals(ScanStatus.SUCCESS, r.status(), r.errors().toString());
			assertEquals(List.of("WmRoot", "PkgSecret"), r.excludedPackages());
			List<String> log = server.requestLog();
			assertTrue(log.stream().anyMatch(l -> l.contains("package=PkgA")), log.toString());
			assertTrue(log.stream().noneMatch(l -> l.contains("WmRoot") || l.contains("PkgSecret")), log.toString());
			try (IndexSnapshot s = store.openCurrent().get()) {
				assertEquals(1, s.artifacts().size());
			}
		}
	}

	@Test
	void excludedListSurvivesInTheIndexFileAndLaterScansReplaceIt() throws Exception {
		scan(world(1, "PkgA", "WmRoot"), profile(), "Wm.*");
		assertEquals(List.of("WmRoot"), current().report().get().excludedPackages());
		scan(world(1, "PkgA", "WmRoot"), profile());
		assertTrue(current().report().get().excludedPackages().isEmpty());
		assertEquals(Set.of("PkgA", "WmRoot"), packagesOf(current())); // no longer excluded: indexed again
		for (PackageScanResult pr : current().report().get().packageResults()) {
			assertEquals(ScanStatus.SUCCESS, pr.status());
		}
	}
}
