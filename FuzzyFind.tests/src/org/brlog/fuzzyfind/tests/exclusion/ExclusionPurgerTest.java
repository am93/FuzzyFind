package org.brlog.fuzzyfind.tests.exclusion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.brlog.fuzzyfind.exclusion.ExclusionEntry;
import org.brlog.fuzzyfind.exclusion.ExclusionPurger;
import org.brlog.fuzzyfind.exclusion.PackageExclusions;
import org.brlog.fuzzyfind.index.FileIndexStore;
import org.brlog.fuzzyfind.index.IndexGeneration;
import org.brlog.fuzzyfind.index.IndexSnapshot;
import org.brlog.fuzzyfind.model.ArtifactId;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.ArtifactType;
import org.brlog.fuzzyfind.model.PackageInfo;
import org.brlog.fuzzyfind.model.PackageScanResult;
import org.brlog.fuzzyfind.model.ScanReport;
import org.brlog.fuzzyfind.model.ScanStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ExclusionPurgerTest {
	private static final String P = "11111111-2222-3333-4444-555555555555";

	@TempDir
	Path root;

	private static ArtifactRecord rec(String pkg, String name) {
		return ArtifactRecord.builder(new ArtifactId(P, pkg, pkg.toLowerCase() + ":" + name), name)
				.type(ArtifactType.SERVICE_FLOW).build();
	}

	private FileIndexStore seed() throws Exception {
		FileIndexStore store = new FileIndexStore(root, P);
		try (IndexGeneration g = store.beginGeneration()) {
			for (String pkg : new String[] { "PkgA", "WmRoot", "WmFailed", "PkgOff", "Empty_Test" }) {
				g.addPackage(new PackageInfo(pkg, "", !pkg.equals("PkgOff"), "1", null));
			}
			g.addArtifacts(List.of(rec("PkgA", "a1"), rec("PkgA", "a2"), rec("WmRoot", "w1"), rec("WmRoot", "w2"),
					rec("WmFailed", "f1"), rec("PkgOff", "o1")));
			Instant t = Instant.parse("2026-01-01T00:00:00Z");
			g.commit(new ScanReport(P, ScanStatus.PARTIAL, t, t,
					List.of(new PackageScanResult("PkgA", ScanStatus.SUCCESS, 2, 1, ""),
							new PackageScanResult("WmRoot", ScanStatus.SUCCESS, 2, 1, ""),
							new PackageScanResult("WmFailed", ScanStatus.FAILED, 0, 1, "kept 1")),
					List.of("PkgOff"), List.of("old problem"), "http://h:5555"));
		}
		return store;
	}

	private static PackageExclusions ex(String... p) {
		return PackageExclusions.of(java.util.Arrays.stream(p).map(ExclusionEntry::enabled).toList(), Set.of());
	}

	private static Set<String> names(IndexSnapshot s) {
		Set<String> out = new TreeSet<>();
		for (ArtifactRecord r : s.artifacts()) {
			out.add(r.id().packageName() + "/" + r.id().qualifiedName());
		}
		return out;
	}

	@Test
	void purgeWritesANewGenerationWithoutTheExcludedPackagesEvenFailedOnes() throws Exception {
		FileIndexStore store = seed();
		ExclusionPurger.Result r = ExclusionPurger.purge(store, ex("Wm.*", ".*_Test"), () -> false);
		assertEquals(ExclusionPurger.Result.Kind.PURGED, r.kind());
		assertEquals(List.of("Empty_Test", "WmFailed", "WmRoot"), r.packages());
		assertEquals(3, r.artifacts());
		try (IndexSnapshot s = store.openCurrent().get()) {
			assertEquals(2, s.generation());
			assertEquals(Set.of("PkgA/pkga:a1", "PkgA/pkga:a2", "PkgOff/pkgoff:o1"), names(s));
			assertEquals(Set.of("PkgA", "PkgOff"), new TreeSet<>(s.artifacts().packages().stream().map(PackageInfo::name).toList()));
			ScanReport rep = s.report().get();
			assertEquals(ScanStatus.PARTIAL, rep.status());
			assertEquals("http://h:5555", rep.serverFingerprint());
			assertEquals(List.of("PkgA"), rep.packageResults().stream().map(PackageScanResult::packageName).toList());
			assertEquals(List.of("PkgOff"), rep.skippedPackages()); // disabled keeps its carry-over
			assertEquals(List.of("Empty_Test", "WmFailed", "WmRoot"), rep.excludedPackages());
			assertTrue(rep.errors().contains("old problem"));
			assertTrue(rep.errors().stream().anyMatch(e -> e.startsWith("Purged 3 artifact(s) of 3")), rep.errors().toString());
		}
	}

	@Test
	void purgeIsRefusedWhileAScanIsActiveAndChangesNothing() throws Exception {
		FileIndexStore store = seed();
		ExclusionPurger.Result r = ExclusionPurger.purge(store, ex("Wm.*"), () -> true);
		assertEquals(ExclusionPurger.Result.Kind.BUSY, r.kind());
		try (IndexSnapshot s = store.openCurrent().get()) {
			assertEquals(1, s.generation());
			assertEquals(6, s.artifacts().size());
		}
	}

	@Test
	void purgeIsBusyWhenAnotherWriterHoldsTheStoreAndLeavesItUntouched() throws Exception {
		FileIndexStore store = seed();
		try (IndexGeneration other = store.beginGeneration()) {
			ExclusionPurger.Result r = ExclusionPurger.purge(store, ex("Wm.*"), () -> false);
			assertEquals(ExclusionPurger.Result.Kind.BUSY, r.kind());
		}
		assertEquals(1, store.openCurrent().get().generation());
	}

	@Test
	void nothingMatchingNoRulesOrNoIndexWritesNoGeneration() throws Exception {
		FileIndexStore store = seed();
		assertEquals(ExclusionPurger.Result.Kind.NOTHING_TO_PURGE,
				ExclusionPurger.purge(store, ex("Nope.*"), () -> false).kind());
		assertEquals(ExclusionPurger.Result.Kind.NOTHING_TO_PURGE,
				ExclusionPurger.purge(store, PackageExclusions.none(), () -> false).kind());
		assertEquals(1, store.openCurrent().get().generation());
		FileIndexStore empty = new FileIndexStore(root.resolve("other"), "22222222-2222-3333-4444-555555555555");
		assertEquals(ExclusionPurger.Result.Kind.NOTHING_TO_PURGE, ExclusionPurger.purge(empty, ex(".*"), () -> false).kind());
	}

	@Test
	void profileExplicitNamesArePurgedToo() throws Exception {
		FileIndexStore store = seed();
		PackageExclusions e = PackageExclusions.of(List.of(), Set.of("PkgA"));
		assertEquals(ExclusionPurger.Result.Kind.PURGED, ExclusionPurger.purge(store, e, () -> false).kind());
		assertFalse(names(store.openCurrent().get()).stream().anyMatch(n -> n.startsWith("PkgA/")));
	}

	@Test
	void purgingTwiceIsIdempotent() throws Exception {
		FileIndexStore store = seed();
		assertEquals(ExclusionPurger.Result.Kind.PURGED, ExclusionPurger.purge(store, ex("Wm.*"), () -> false).kind());
		assertEquals(ExclusionPurger.Result.Kind.NOTHING_TO_PURGE, ExclusionPurger.purge(store, ex("Wm.*"), () -> false).kind());
		assertEquals(2, store.openCurrent().get().generation());
	}

	@Test
	void excludedListRoundTripsEvenWithoutAServerFingerprintAndOldReportsStillLoad() throws Exception {
		FileIndexStore store = new FileIndexStore(root, P);
		Instant t = Instant.parse("2026-01-01T00:00:00Z");
		try (IndexGeneration g = store.beginGeneration()) {
			g.addArtifacts(List.of(rec("PkgA", "a1")));
			g.commit(new ScanReport(P, ScanStatus.SUCCESS, t, t, List.of(), List.of(), List.of(), "", List.of("X", "Y;z")));
		}
		ScanReport r = store.openCurrent().get().report().get();
		assertEquals("", r.serverFingerprint());
		assertEquals(List.of("X", "Y;z"), r.excludedPackages());
		try (IndexGeneration g = store.beginGeneration()) {
			g.addArtifacts(List.of(rec("PkgA", "a1")));
			g.commit(new ScanReport(P, ScanStatus.SUCCESS, t, t, List.of(), List.of(), List.of(), "http://h"));
		}
		ScanReport r2 = store.openCurrent().get().report().get();
		assertEquals("http://h", r2.serverFingerprint());
		assertTrue(r2.excludedPackages().isEmpty());
	}
}
