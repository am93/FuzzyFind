package org.brlog.fuzzyfind.tests.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;

import org.brlog.fuzzyfind.connector.CancellationToken;
import org.brlog.fuzzyfind.connector.ConnectorException;
import org.brlog.fuzzyfind.connector.ConnectorException.ErrorKind;
import org.brlog.fuzzyfind.discovery.ArtifactDiscoverer;
import org.brlog.fuzzyfind.discovery.DiscoveryOptions;
import org.brlog.fuzzyfind.index.FileIndexStore;
import org.brlog.fuzzyfind.index.IndexSnapshot;
import org.brlog.fuzzyfind.model.ArtifactId;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.ArtifactType;
import org.brlog.fuzzyfind.model.PackageScanResult;
import org.brlog.fuzzyfind.model.ScanReport;
import org.brlog.fuzzyfind.model.ScanStatus;
import org.brlog.fuzzyfind.model.ServerProfile;
import org.brlog.fuzzyfind.scan.ScanRunner;
import org.brlog.fuzzyfind.tests.support.FakeConnector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end: ScanRunner + ArtifactDiscoverer + the REAL FileIndexStore (not the in-memory double), scripted by a fake
 * connector. Covers carry-over of PARTIAL/FAILED packages, fresh-beats-old, the "read nothing" guards, the total
 * artifact cap and the server fingerprint.
 */
class ScanRunnerFileStoreTest {
	private static final String P = "11111111-2222-3333-4444-555555555555";
	private static final CancellationToken NONE = CancellationToken.NONE;

	@TempDir
	Path root;

	private static ServerProfile profile(String host) {
		return ServerProfile.builder().id(P).name("n").host(host).username("u").build();
	}

	private ScanReport scan(FakeConnector c, ServerProfile p, DiscoveryOptions o) {
		return new ScanRunner((profile, creds) -> c, new ArtifactDiscoverer(o)).run(p, pr -> new char[0],
				new FileIndexStore(root, P), NONE, x -> {
				});
	}

	private ScanReport scan(FakeConnector c) {
		return scan(c, profile("h1"), DiscoveryOptions.defaults().withEnrichment(false));
	}

	private IndexSnapshot current() throws Exception {
		return new FileIndexStore(root, P).openCurrent().get();
	}

	private static Set<String> names(IndexSnapshot s) {
		Set<String> out = new TreeSet<>();
		int n = 0;
		for (ArtifactRecord r : s.artifacts()) {
			out.add(r.id().packageName() + "/" + r.id().qualifiedName());
			n++;
		}
		assertEquals(n, out.size(), "duplicate ids in the index");
		assertEquals(n, s.artifacts().size());
		return out;
	}

	private static ConnectorException forbidden() {
		return new ConnectorException(ErrorKind.FORBIDDEN, "no access");
	}

	/** PkgA: folders a (x, y) and b (z, sub folder b.sub with w). */
	private static FakeConnector world(boolean yExists, boolean zExists, boolean bForbidden) {
		FakeConnector c = new FakeConnector(P).pkg("PkgA");
		c.child("PkgA", "", "a", ArtifactType.FOLDER).child("PkgA", "", "b", ArtifactType.FOLDER);
		c.child("PkgA", "a", "a:x", ArtifactType.SERVICE_FLOW);
		if (yExists) {
			c.child("PkgA", "a", "a:y", ArtifactType.SERVICE_FLOW);
		}
		if (bForbidden) {
			c.fail("PkgA", "b", forbidden());
		} else {
			if (zExists) {
				c.child("PkgA", "b", "b:z", ArtifactType.SERVICE_FLOW);
			}
			c.child("PkgA", "b", "b.sub", ArtifactType.FOLDER);
			c.child("PkgA", "b.sub", "b.sub:w", ArtifactType.SERVICE_FLOW);
		}
		return c;
	}

	@Test
	void partialPackageDropsDeletedLeafInReadableFolderAndKeepsForbiddenSubtree() throws Exception {
		assertEquals(ScanStatus.SUCCESS, scan(world(true, true, false)).status());
		assertEquals(Set.of("PkgA/a", "PkgA/b", "PkgA/a:x", "PkgA/a:y", "PkgA/b:z", "PkgA/b.sub", "PkgA/b.sub:w"),
				names(current()));

		ScanReport r2 = scan(world(false, true, true)); // a:y deleted on the server, folder b now forbidden
		assertEquals(ScanStatus.PARTIAL, r2.status(), r2.errors().toString());
		PackageScanResult pa = r2.packageResults().get(0);
		assertEquals(ScanStatus.PARTIAL, pa.status());
		assertTrue(pa.message().contains("kept 3"), pa.message());
		assertEquals(Set.of("PkgA/a", "PkgA/b", "PkgA/a:x", "PkgA/b:z", "PkgA/b.sub", "PkgA/b.sub:w"), names(current()));

		// two-scan sequence continues: b readable again and z deleted -> SUCCESS, z gone, w stays
		ScanReport r3 = scan(world(false, false, false));
		assertEquals(ScanStatus.SUCCESS, r3.status(), r3.errors().toString());
		assertEquals(Set.of("PkgA/a", "PkgA/b", "PkgA/a:x", "PkgA/b.sub", "PkgA/b.sub:w"), names(current()));
		assertEquals(3, current().generation());
	}

	@Test
	void failedPackageKeepsEverythingAndOthersAreReplaced() throws Exception {
		FakeConnector c1 = world(true, true, false).pkg("PkgB");
		c1.child("PkgB", "", "q", ArtifactType.FOLDER).child("PkgB", "q", "q:old", ArtifactType.SERVICE_FLOW);
		assertEquals(ScanStatus.SUCCESS, scan(c1).status());

		FakeConnector c2 = new FakeConnector(P).pkg("PkgA").pkg("PkgB");
		c2.fail("PkgA", "", forbidden()); // PkgA root unreadable -> FAILED
		c2.child("PkgB", "", "q", ArtifactType.FOLDER).child("PkgB", "q", "q:new", ArtifactType.SERVICE_FLOW);
		ScanReport r = scan(c2);
		assertEquals(ScanStatus.PARTIAL, r.status());
		assertEquals(ScanStatus.FAILED, r.packageResults().get(0).status());
		Set<String> n = names(current());
		assertTrue(n.containsAll(Set.of("PkgA/a", "PkgA/a:x", "PkgA/a:y", "PkgA/b", "PkgA/b:z", "PkgA/b.sub", "PkgA/b.sub:w")), n.toString());
		assertTrue(n.contains("PkgB/q:new"));
		assertFalse(n.contains("PkgB/q:old"));
	}

	private static ArtifactRecord described(String qn, String desc) {
		String name = qn.substring(qn.indexOf(':') + 1);
		return ArtifactRecord.builder(new ArtifactId(P, "PkgA", qn), name).type(ArtifactType.SERVICE_FLOW)
				.description(desc).build();
	}

	@Test
	void freshRecordsBeatOldOnesWhenTheArtifactLimitIsHit() throws Exception {
		FakeConnector c1 = new FakeConnector(P).pkg("PkgA").child("PkgA", "", "a", ArtifactType.FOLDER);
		for (String s : new String[] { "x", "y", "z" }) {
			c1.child("PkgA", "a", described("a:" + s, "old"));
		}
		assertEquals(ScanStatus.SUCCESS, scan(c1).status());

		FakeConnector c2 = new FakeConnector(P).pkg("PkgA").child("PkgA", "", "a", ArtifactType.FOLDER);
		for (String s : new String[] { "x", "y", "z" }) {
			c2.child("PkgA", "a", described("a:" + s, "new"));
		}
		// limit 3: folder a + two leaves are read, the listing of "a" is incomplete (skipped) -> old z is kept
		ScanReport r = scan(c2, profile("h1"), new DiscoveryOptions(64, 3, 25, 3, false));
		assertEquals(ScanStatus.PARTIAL, r.status());
		IndexSnapshot s = current();
		assertEquals(Set.of("PkgA/a", "PkgA/a:x", "PkgA/a:y", "PkgA/a:z"), names(s));
		assertEquals("new", s.artifacts().get(new ArtifactId(P, "PkgA", "a:x")).get().description());
		assertEquals("new", s.artifacts().get(new ArtifactId(P, "PkgA", "a:y")).get().description());
		assertEquals("old", s.artifacts().get(new ArtifactId(P, "PkgA", "a:z")).get().description());

		// limit hit while listing the package root ("" is skipped): old records must never overwrite fresh ones
		FakeConnector o1 = new FakeConnector(P).pkg("PkgA");
		FakeConnector o2 = new FakeConnector(P).pkg("PkgA");
		for (String q : new String[] { "r:r1", "r:r2", "r:r3" }) {
			o1.child("PkgA", "", described(q, "old"));
			o2.child("PkgA", "", described(q, "new"));
		}
		assertEquals(ScanStatus.SUCCESS, scan(o1).status());
		ScanReport r2 = scan(o2, profile("h1"), new DiscoveryOptions(64, 2, 25, 3, false));
		assertEquals(ScanStatus.PARTIAL, r2.status());
		IndexSnapshot s2 = current();
		assertEquals(Set.of("PkgA/r:r1", "PkgA/r:r2", "PkgA/r:r3"), names(s2));
		assertEquals("new", s2.artifacts().get(new ArtifactId(P, "PkgA", "r:r1")).get().description());
		assertEquals("new", s2.artifacts().get(new ArtifactId(P, "PkgA", "r:r2")).get().description());
		assertEquals("old", s2.artifacts().get(new ArtifactId(P, "PkgA", "r:r3")).get().description());
	}

	@Test
	void packageThatSuddenlyReturnsNothingKeepsItsPreviousArtifactsAndIsPartial() throws Exception {
		assertEquals(ScanStatus.SUCCESS, scan(world(true, true, false)).status());
		ScanReport r = scan(new FakeConnector(P).pkg("PkgA")); // root listing empty (login page, lost permissions...)
		assertEquals(ScanStatus.PARTIAL, r.status());
		assertEquals(ScanStatus.PARTIAL, r.packageResults().get(0).status());
		assertTrue(r.errors().stream().anyMatch(e -> e.contains("returned no artifacts")), r.errors().toString());
		assertEquals(7, names(current()).size());
	}

	@Test
	void scanThatReadsNothingIsPartialWithAnExplanationButStillCommits() throws Exception {
		ScanReport r = scan(new FakeConnector(P).pkg("PkgA"));
		assertEquals(ScanStatus.PARTIAL, r.status());
		assertTrue(r.errors().stream().anyMatch(e -> e.contains("no artifacts at all")), r.errors().toString());
		assertEquals(0, current().artifacts().size());
	}

	@Test
	void dropBelowHalfOfAHugePreviousIndexIsPartialAndMergesThePreviousArtifacts() throws Exception {
		FakeConnector c1 = new FakeConnector(P).pkg("PkgA").child("PkgA", "", "a", ArtifactType.FOLDER);
		for (int i = 0; i < 150; i++) {
			c1.child("PkgA", "a", "a:s" + i, ArtifactType.SERVICE_FLOW);
		}
		assertEquals(ScanStatus.SUCCESS, scan(c1).status());
		FakeConnector c2 = new FakeConnector(P).pkg("PkgA").child("PkgA", "", "a", ArtifactType.FOLDER);
		for (int i = 0; i < 20; i++) {
			c2.child("PkgA", "a", described("a:s" + i, "fresh"));
		}
		ScanReport r = scan(c2);
		assertEquals(ScanStatus.PARTIAL, r.status());
		assertTrue(r.errors().stream().anyMatch(e -> e.contains("dropped from 151 to")), r.errors().toString());
		IndexSnapshot s = current();
		assertEquals(151, names(s).size());
		assertEquals("fresh", s.artifacts().get(new ArtifactId(P, "PkgA", "a:s3")).get().description());
	}

	@Test
	void totalArtifactCapMakesTheScanPartialAndKeepsUnscannedPackages() throws Exception {
		FakeConnector c1 = new FakeConnector(P).pkg("PkgA").pkg("PkgB").pkg("PkgC");
		c1.child("PkgA", "", "a", ArtifactType.FOLDER).child("PkgA", "a", "a:x", ArtifactType.SERVICE_FLOW);
		c1.child("PkgB", "", "b", ArtifactType.FOLDER).child("PkgB", "b", "b:x", ArtifactType.SERVICE_FLOW);
		c1.child("PkgC", "", "c", ArtifactType.FOLDER).child("PkgC", "c", "c:x", ArtifactType.SERVICE_FLOW);
		assertEquals(ScanStatus.SUCCESS, scan(c1).status());
		assertEquals(6, names(current()).size());

		ScanReport r = scan(c1, profile("h1"), DiscoveryOptions.defaults().withEnrichment(false).withMaxTotalArtifacts(3));
		assertEquals(ScanStatus.PARTIAL, r.status(), r.errors().toString());
		assertTrue(r.errors().stream().anyMatch(e -> e.contains("Total artifact limit of 3")), r.errors().toString());
		assertEquals(ScanStatus.FAILED, r.packageResults().get(2).status());
		assertTrue(r.packageResults().get(2).message().contains("kept 2"), r.packageResults().get(2).message());
		assertEquals(6, names(current()).size()); // nothing lost: B/C came from the previous index
	}

	@Test
	void editingTheServerAddressDiscardsTheOldServersArtifacts() throws Exception {
		FakeConnector c1 = world(true, true, false).pkg("PkgB");
		c1.child("PkgB", "", "q", ArtifactType.FOLDER).child("PkgB", "q", "q:old", ArtifactType.SERVICE_FLOW);
		assertEquals(ScanStatus.SUCCESS, scan(c1, profile("OldHost"), DiscoveryOptions.defaults().withEnrichment(false)).status());
		assertEquals("http://oldhost:5555", current().report().get().serverFingerprint());

		// same profile id, new host; PkgB is forbidden now and must NOT inherit the other server's artifacts
		FakeConnector c2 = new FakeConnector(P).pkg("PkgA").pkg("PkgB");
		c2.child("PkgA", "", "a", ArtifactType.FOLDER).child("PkgA", "a", "a:x", ArtifactType.SERVICE_FLOW);
		c2.fail("PkgB", "", forbidden());
		ScanReport r = scan(c2, profile("NewHost"), DiscoveryOptions.defaults().withEnrichment(false));
		assertEquals(ScanStatus.PARTIAL, r.status());
		assertTrue(r.errors().stream().anyMatch(e -> e.contains("different server address")), r.errors().toString());
		assertEquals(Set.of("PkgA/a", "PkgA/a:x"), names(current()));
		assertEquals("http://newhost:5555", current().report().get().serverFingerprint());

		// the same server again: carry-over works as before
		FakeConnector c3 = new FakeConnector(P).pkg("PkgA").pkg("PkgB");
		c3.child("PkgA", "", "a", ArtifactType.FOLDER);
		c3.child("PkgA", "a", "a:x", ArtifactType.SERVICE_FLOW);
		c3.child("PkgB", "", "q", ArtifactType.FOLDER).child("PkgB", "q", "q:keep", ArtifactType.SERVICE_FLOW);
		assertEquals(ScanStatus.SUCCESS, scan(c3, profile("NewHost"), DiscoveryOptions.defaults().withEnrichment(false)).status());
		c2 = new FakeConnector(P).pkg("PkgA").pkg("PkgB");
		c2.child("PkgA", "", "a", ArtifactType.FOLDER).child("PkgA", "a", "a:x", ArtifactType.SERVICE_FLOW);
		c2.fail("PkgB", "", forbidden());
		assertEquals(ScanStatus.PARTIAL, scan(c2, profile("NEWHOST"), DiscoveryOptions.defaults().withEnrichment(false)).status());
		assertTrue(names(current()).contains("PkgB/q:keep"));
	}
}
