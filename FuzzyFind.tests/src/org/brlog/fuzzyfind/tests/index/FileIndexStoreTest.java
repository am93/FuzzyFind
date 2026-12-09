package org.brlog.fuzzyfind.tests.index;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.CRC32;

import org.brlog.fuzzyfind.connector.CancellationToken;
import org.brlog.fuzzyfind.index.ArtifactIndex;
import org.brlog.fuzzyfind.index.FileIndexStore;
import org.brlog.fuzzyfind.index.IndexGeneration;
import org.brlog.fuzzyfind.index.IndexMigrator;
import org.brlog.fuzzyfind.index.IndexSnapshot;
import org.brlog.fuzzyfind.index.IndexStore;
import org.brlog.fuzzyfind.model.ArtifactId;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.ArtifactType;
import org.brlog.fuzzyfind.model.PackageInfo;
import org.brlog.fuzzyfind.model.PackageScanResult;
import org.brlog.fuzzyfind.model.ScanReport;
import org.brlog.fuzzyfind.model.ScanStatus;
import org.brlog.fuzzyfind.search.FuzzySearchEngine;
import org.brlog.fuzzyfind.search.SearchQuery;
import org.brlog.fuzzyfind.search.SearchResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FileIndexStoreTest {

	private static final String P = "11111111-2222-3333-4444-555555555555";
	private static final String Q = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee";

	@TempDir
	Path root;

	private static ArtifactRecord rec(String profile, String pkg, String name) {
		return ArtifactRecord.builder(new ArtifactId(profile, pkg, "ns." + pkg.toLowerCase() + ":" + name), name)
				.namespace("ns." + pkg.toLowerCase()).type(ArtifactType.SERVICE_FLOW).build();
	}

	private static ScanReport report(ScanStatus status, List<PackageScanResult> results, List<String> skipped) {
		return report(P, status, results, skipped);
	}

	private static ScanReport report(String profile, ScanStatus status, List<PackageScanResult> results,
			List<String> skipped) {
		return new ScanReport(profile, status, Instant.parse("2024-01-01T00:00:00Z"),
				Instant.parse("2024-01-01T00:00:05Z"), results, skipped, List.of());
	}

	private static PackageScanResult ok(String pkg, int n) {
		return new PackageScanResult(pkg, ScanStatus.SUCCESS, n, 10, "");
	}

	private static PackageScanResult res(String pkg, ScanStatus st, int n) {
		return new PackageScanResult(pkg, st, n, 10, st == ScanStatus.SUCCESS ? "" : "boom");
	}

	private static long commitSimple(IndexStore store, String profile, String pkg, int n) throws IOException {
		try (IndexGeneration g = store.beginGeneration()) {
			g.addPackage(new PackageInfo(pkg, "d", true, "1.0", 5L));
			List<ArtifactRecord> l = new ArrayList<>();
			for (int i = 0; i < n; i++) {
				l.add(rec(profile, pkg, "svc" + i));
			}
			g.addArtifacts(l);
			return g.commit(report(profile, ScanStatus.SUCCESS, List.of(ok(pkg, n)), List.of())).generation();
		}
	}

	private static Set<String> names(IndexSnapshot s) {
		Set<String> r = new TreeSet<>();
		for (ArtifactRecord a : s.artifacts()) {
			r.add(a.id().packageName() + "/" + a.name());
		}
		return r;
	}

	private Path genFile(String profile, long gen) {
		return root.resolve(profile).resolve("gen-" + gen).resolve("index.dat");
	}

	@Test
	void roundTripKeepsEveryField() throws Exception {
		FileIndexStore store = new FileIndexStore(root, P);
		assertEquals(Optional.empty(), store.openCurrent());
		ArtifactRecord full = ArtifactRecord.builder(new ArtifactId(P, "PkgA", "ns.a:café 日本"), "café 日本")
				.namespace("ns.a").type(ArtifactType.of("future.kind")).description("multi\nline ☃ description")
				.displayName("Shown").parentFolder("ns").lastModified(1700000000000L).extra("k1", "v1")
				.extra("k2", "").build();
		ArtifactRecord plain = rec(P, "PkgB", "plain");
		PackageInfo pa = new PackageInfo("PkgA", "desc", true, "9.9", 123L);
		PackageInfo pb = new PackageInfo("PkgB", null, false, null, null);
		ScanReport rep = new ScanReport(P, ScanStatus.PARTIAL, Instant.parse("2024-05-05T10:00:00.123456789Z"),
				Instant.parse("2024-05-05T10:00:09Z"),
				List.of(ok("PkgA", 1), new PackageScanResult("PkgB", ScanStatus.PARTIAL, 1, 77, "some ünicode msg")),
				List.of("Skipped1"), List.of("err1", "err2"));
		long gen;
		try (IndexGeneration g = store.beginGeneration()) {
			g.addPackage(pa);
			g.addPackage(pb);
			g.addArtifacts(List.of(full, plain));
			gen = g.commit(rep).generation();
		}
		assertEquals(1, gen);
		for (IndexStore s : new IndexStore[] { store, new FileIndexStore(root, P) }) {
			IndexSnapshot snap = s.openCurrent().get();
			assertEquals(1, snap.generation());
			assertEquals(IndexStore.CURRENT_VERSION, snap.schemaVersion());
			assertNotNull(snap.createdAt());
			assertEquals(rep, snap.report().get());
			ArtifactIndex idx = snap.artifacts();
			assertEquals(P, idx.profileId());
			assertEquals(2, idx.size());
			assertEquals(full, idx.get(full.id()).get());
			assertEquals(plain, idx.get(plain.id()).get());
			assertEquals(List.of(pa, pb), idx.packages());
			assertFalse(idx.get(new ArtifactId(P, "PkgA", "nope")).isPresent());
			List<ArtifactRecord> iterated = new ArrayList<>();
			idx.forEach(iterated::add);
			assertEquals(List.of(full, plain), iterated);
			assertFalse(ArtifactType.of("future.kind").isRegistered());
			assertEquals("future.kind", idx.get(full.id()).get().type().id());
		}
	}

	@Test
	void abortAndFailedScanLeavePreviousGenerationCurrent() throws Exception {
		FileIndexStore store = new FileIndexStore(root, P);
		commitSimple(store, P, "PkgA", 3);
		try (IndexGeneration g = store.beginGeneration()) {
			g.addArtifacts(List.of(rec(P, "PkgA", "new")));
			// closed without commit => aborted
		}
		IndexGeneration g2 = store.beginGeneration();
		g2.addArtifacts(List.of(rec(P, "PkgA", "other")));
		g2.abort();
		g2.abort(); // idempotent
		IndexGeneration g3 = store.beginGeneration();
		g3.addArtifacts(List.of(rec(P, "PkgA", "other")));
		assertThrows(IllegalStateException.class,
				() -> g3.commit(report(ScanStatus.FAILED, List.of(res("PkgA", ScanStatus.FAILED, 0)), List.of())));
		IndexSnapshot s = store.openCurrent().get();
		assertEquals(1, s.generation());
		assertEquals(3, s.artifacts().size());
		try (Stream<Path> files = Files.list(root.resolve(P))) {
			assertEquals(Set.of("CURRENT", "gen-1"), files.map(p -> p.getFileName().toString()).collect(Collectors.toSet()));
		}
		// a new writer is allowed after abort, numbering continues
		assertEquals(2, store.beginGeneration().number());
	}

	@Test
	void onlyOneWriterAtATime() throws Exception {
		FileIndexStore store = new FileIndexStore(root, P);
		try (IndexGeneration g = store.beginGeneration()) {
			assertThrows(IllegalStateException.class, store::beginGeneration);
			assertEquals(1, g.number());
		}
		store.beginGeneration().close();
	}

	@Test
	void recordsOfOtherProfilesAreRejected() throws Exception {
		FileIndexStore store = new FileIndexStore(root, P);
		try (IndexGeneration g = store.beginGeneration()) {
			assertThrows(IllegalArgumentException.class, () -> g.addArtifacts(List.of(rec(Q, "PkgA", "x"))));
		}
	}

	@Test
	void newestGenerationCorruptFallsBackToPreviousValid() throws Exception {
		FileIndexStore store = new FileIndexStore(root, P);
		commitSimple(store, P, "PkgA", 2);
		commitSimple(store, P, "PkgA", 5);
		assertEquals(5, store.openCurrent().get().artifacts().size());
		// truncate the newest file (torn write)
		byte[] b = Files.readAllBytes(genFile(P, 2));
		Files.write(genFile(P, 2), java.util.Arrays.copyOf(b, b.length / 2));
		IndexSnapshot s = new FileIndexStore(root, P).openCurrent().get();
		assertEquals(1, s.generation());
		assertEquals(2, s.artifacts().size());
		// flipped byte in the middle: checksum catches it
		Files.write(genFile(P, 2), b);
		assertEquals(2, new FileIndexStore(root, P).openCurrent().get().generation());
		b[b.length / 2] ^= 0x55;
		Files.write(genFile(P, 2), b);
		assertEquals(1, new FileIndexStore(root, P).openCurrent().get().generation());
		// garbage pointer does not matter
		Files.write(root.resolve(P).resolve("CURRENT"), "not-a-number".getBytes(StandardCharsets.US_ASCII));
		assertEquals(1, new FileIndexStore(root, P).openCurrent().get().generation());
		// everything corrupt => no index (rebuildable cache)
		Files.write(genFile(P, 1), new byte[] { 1, 2, 3 });
		assertEquals(Optional.empty(), new FileIndexStore(root, P).openCurrent());
	}

	@Test
	void crashMidWriteLeavesNoTraceAndPreviousStaysCurrent() throws Exception {
		FileIndexStore store = new FileIndexStore(root, P);
		commitSimple(store, P, "PkgA", 4);
		// simulate a crash: half written temp generation next to the committed one
		Path tmp = root.resolve(P).resolve("tmp-2");
		Files.createDirectories(tmp);
		Files.write(tmp.resolve("index.dat"), Files.readAllBytes(genFile(P, 1)), java.nio.file.StandardOpenOption.CREATE);
		Files.write(tmp.resolve("index.dat"), new byte[] { 'F', 'F', 'I' });
		FileIndexStore reopened = new FileIndexStore(root, P);
		assertEquals(4, reopened.openCurrent().get().artifacts().size());
		assertEquals(2, commitSimpleNumber(reopened));
		assertFalse(Files.exists(tmp));
	}

	private long commitSimpleNumber(IndexStore s) throws IOException {
		return commitSimple(s, P, "PkgA", 1);
	}

	@Test
	void keepsNewestAndOnePredecessor() throws Exception {
		FileIndexStore store = new FileIndexStore(root, P);
		for (int i = 1; i <= 4; i++) {
			assertEquals(i, commitSimple(store, P, "PkgA", i));
		}
		try (Stream<Path> files = Files.list(root.resolve(P))) {
			assertEquals(Set.of("CURRENT", "gen-3", "gen-4"), files.map(p -> p.getFileName().toString()).collect(Collectors.toSet()));
		}
		assertEquals(4, store.openCurrent().get().artifacts().size());
	}

	/** Test migrator: v0 only differs from v1 by the version number (and therefore the checksum). */
	private static final class V0ToV1 implements IndexMigrator {
		@Override
		public int fromVersion() {
			return 0;
		}

		@Override
		public int toVersion() {
			return 1;
		}

		@Override
		public void migrate(Path dir) throws IOException {
			Path f = dir.resolve("index.dat");
			byte[] b = Files.readAllBytes(f);
			b[8] = 0;
			b[9] = 0;
			b[10] = 0;
			b[11] = 1;
			CRC32 crc = new CRC32();
			crc.update(b, 0, b.length - 8);
			long c = crc.getValue();
			for (int i = 0; i < 8; i++) {
				b[b.length - 8 + i] = (byte) (c >>> (56 - 8 * i));
			}
			Files.write(f, b);
		}
	}

	private void downgradeToVersion(long gen, int version) throws IOException {
		byte[] b = Files.readAllBytes(genFile(P, gen));
		b[8] = (byte) (version >>> 24);
		b[9] = (byte) (version >>> 16);
		b[10] = (byte) (version >>> 8);
		b[11] = (byte) version;
		Files.write(genFile(P, gen), b);
	}

	@Test
	void olderSchemaIsMigratedAndUnknownSchemaIsIgnored() throws Exception {
		FileIndexStore store = new FileIndexStore(root, P);
		commitSimple(store, P, "PkgA", 3);
		downgradeToVersion(1, 0);
		// no migrator: treated as absent
		assertEquals(Optional.empty(), new FileIndexStore(root, P).openCurrent());
		// with migrator: readable, original schema version reported, file rewritten in place
		IndexSnapshot s = new FileIndexStore(root, P, List.of(new V0ToV1())).openCurrent().get();
		assertEquals(3, s.artifacts().size());
		assertEquals(0, s.schemaVersion());
		IndexSnapshot again = new FileIndexStore(root, P).openCurrent().get();
		assertEquals(3, again.artifacts().size());
		assertEquals(1, again.schemaVersion());
		// version from the future: skipped (no downgrade path)
		downgradeToVersion(1, 99);
		assertEquals(Optional.empty(), new FileIndexStore(root, P, List.of(new V0ToV1())).openCurrent());
		// a failing migrator discards the generation instead of corrupting anything
		downgradeToVersion(1, 0);
		IndexMigrator bad = new IndexMigrator() {
			@Override
			public int fromVersion() {
				return 0;
			}

			@Override
			public int toVersion() {
				return 1;
			}

			@Override
			public void migrate(Path dir) throws IOException {
				throw new IOException("cannot migrate");
			}
		};
		assertEquals(Optional.empty(), new FileIndexStore(root, P, List.of(bad)).openCurrent());
		assertTrue(Files.exists(genFile(P, 1)));
	}

	@Test
	void profilesAreIsolated() throws Exception {
		FileIndexStore a = new FileIndexStore(root, P);
		FileIndexStore b = new FileIndexStore(root, Q);
		commitSimple(a, P, "PkgA", 2);
		commitSimple(b, Q, "PkgB", 7);
		assertEquals(2, a.openCurrent().get().artifacts().size());
		assertEquals(7, b.openCurrent().get().artifacts().size());
		assertEquals(Q, b.openCurrent().get().artifacts().profileId());
		a.deleteAll();
		assertEquals(Optional.empty(), a.openCurrent());
		assertFalse(Files.exists(root.resolve(P)));
		assertEquals(7, new FileIndexStore(root, Q).openCurrent().get().artifacts().size());
		// the store can be used again after deleteAll
		assertEquals(1, commitSimple(a, P, "PkgA", 1));
	}

	@Test
	void unsafeProfileIdsAreRejected() {
		for (String bad : new String[] { "../evil", "a/b", "..", "", " ", "a\\b", "x/../../y", "/abs" }) {
			assertThrows(IllegalArgumentException.class, () -> new FileIndexStore(root, bad), bad);
		}
		assertThrows(IllegalArgumentException.class, () -> new FileIndexStore(root, null));
	}

	@Test
	void carryOverKeepsFailedPackagesAndReplacesSuccessfulOnesWholesale() throws Exception {
		FileIndexStore store = new FileIndexStore(root, P);
		try (IndexGeneration g = store.beginGeneration()) {
			for (String pkg : new String[] { "A", "B", "C", "D", "E", "F" }) {
				g.addPackage(new PackageInfo(pkg, pkg + " old", true, "1", null));
				g.addArtifacts(List.of(rec(P, pkg, "one"), rec(P, pkg, "two")));
			}
			g.commit(report(ScanStatus.SUCCESS,
					List.of(ok("A", 2), ok("B", 2), ok("C", 2), ok("D", 2), ok("E", 2), ok("F", 2)), List.of()));
		}
		try (IndexGeneration g = store.beginGeneration()) {
			g.addPackage(new PackageInfo("A", "A new", true, "2", null));
			g.addArtifacts(List.of(rec(P, "A", "one"), rec(P, "A", "three"))); // two vanished, three is new
			// B failed completely: nothing added
			g.addPackage(new PackageInfo("E", "E new", true, "2", null));
			g.addArtifacts(List.of(rec(P, "E", "one").toBuilder().description("changed").build())); // E partial
			// C absent from the report and from the scan: package removed on the server
			// D skipped (disabled), F excluded but listed as skipped
			IndexSnapshot s = g.commit(report(ScanStatus.PARTIAL,
					List.of(ok("A", 2), res("B", ScanStatus.FAILED, 0), res("E", ScanStatus.PARTIAL, 1)),
					List.of("D", "F")));
			assertEquals(2, s.generation());
		}
		IndexSnapshot s = new FileIndexStore(root, P).openCurrent().get();
		// E was PARTIAL: the store no longer carries PARTIAL packages (ScanRunner writes exactly the old records below
		// the folders it could not read), so E/two is gone here; the old coarse behaviour kept it
		assertEquals(Set.of("A/one", "A/three", "B/one", "B/two", "D/one", "D/two", "E/one", "F/one", "F/two"),
				names(s));
		ArtifactIndex idx = s.artifacts();
		assertFalse(idx.get(new ArtifactId(P, "A", "ns.a:two")).isPresent());
		assertEquals("changed", idx.get(new ArtifactId(P, "E", "ns.e:one")).get().description());
		assertFalse(idx.get(new ArtifactId(P, "E", "ns.e:two")).isPresent());
		List<String> pkgs = idx.packages().stream().map(PackageInfo::name).sorted().collect(Collectors.toList());
		assertEquals(List.of("A", "B", "D", "E", "F"), pkgs);
		assertEquals("A new", idx.packages().stream().filter(p -> p.name().equals("A")).findFirst().get().description());
		assertEquals("B old", idx.packages().stream().filter(p -> p.name().equals("B")).findFirst().get().description());
	}

	@Test
	void successfulFullRescanDropsEverythingStale() throws Exception {
		FileIndexStore store = new FileIndexStore(root, P);
		commitSimple(store, P, "PkgA", 10);
		try (IndexGeneration g = store.beginGeneration()) {
			g.addArtifacts(List.of(rec(P, "PkgA", "svc1")));
			g.commit(report(ScanStatus.SUCCESS, List.of(ok("PkgA", 1)), List.of()));
		}
		assertEquals(Set.of("PkgA/svc1"), names(store.openCurrent().get()));
	}

	@Test
	void readersSeeEitherOldOrNewGenerationDuringCommit() throws Exception {
		FileIndexStore store = new FileIndexStore(root, P);
		commitSimple(store, P, "PkgA", 1000);
		AtomicReference<Throwable> failure = new AtomicReference<>();
		java.util.concurrent.atomic.AtomicBoolean stop = new java.util.concurrent.atomic.AtomicBoolean();
		List<Thread> readers = new ArrayList<>();
		for (int t = 0; t < 3; t++) {
			Thread th = new Thread(() -> {
				try {
					while (!stop.get()) {
						IndexSnapshot s = store.openCurrent().get();
						int n = s.artifacts().size();
						if (n != 1000 && n != 2000 && n != 3000) {
							throw new AssertionError("torn snapshot with " + n + " records");
						}
						int counted = 0;
						for (ArtifactRecord ignored : s.artifacts()) {
							counted++;
						}
						if (counted != n) {
							throw new AssertionError("inconsistent iteration");
						}
					}
				} catch (Throwable e) {
					failure.set(e);
				}
			});
			readers.add(th);
			th.start();
		}
		commitSimple(store, P, "PkgA", 2000);
		commitSimple(store, P, "PkgA", 3000);
		Thread.sleep(50);
		stop.set(true);
		for (Thread th : readers) {
			th.join();
		}
		assertEquals(null, failure.get());
	}

	@Test
	void snapshotStaysValidAfterNewerGenerationsAreCommitted() throws Exception {
		FileIndexStore store = new FileIndexStore(root, P);
		commitSimple(store, P, "PkgA", 2);
		IndexSnapshot old = store.openCurrent().get();
		commitSimple(store, P, "PkgA", 3);
		commitSimple(store, P, "PkgA", 4); // gen 1 is deleted on disk now
		assertEquals(2, old.artifacts().size());
		assertEquals(4, store.openCurrent().get().artifacts().size());
		old.close();
		assertEquals(2, old.artifacts().size());
	}

	@Test
	void noCredentialMaterialOnDisk() throws Exception {
		// profiles carry no password; the index must not contain an Authorization header or any secret either
		String secret = "S3cr3t-Passw0rd!";
		FileIndexStore store = new FileIndexStore(root, P);
		commitSimple(store, P, "PkgA", 20);
		List<Path> files;
		try (Stream<Path> w = Files.walk(root)) {
			files = w.filter(Files::isRegularFile).collect(Collectors.toList());
		}
		assertFalse(files.isEmpty());
		for (Path f : files) {
			String text = new String(Files.readAllBytes(f), StandardCharsets.ISO_8859_1);
			assertFalse(text.contains(secret), f.toString());
			assertFalse(text.contains("Authorization"), f.toString());
			assertFalse(text.toLowerCase().contains("password"), f.toString());
			assertFalse(text.contains("Basic "), f.toString());
		}
	}

	@Test
	void searchRunsOnTheIndexAloneWithoutAnyServer() throws Exception {
		FileIndexStore store = new FileIndexStore(root, P);
		try (IndexGeneration g = store.beginGeneration()) {
			g.addArtifacts(List.of(rec(P, "WmCustomer", "getCustomerDetails"), rec(P, "WmOrders", "validateOrder")));
			g.commit(report(ScanStatus.SUCCESS, List.of(ok("WmCustomer", 1), ok("WmOrders", 1)), List.of()));
		}
		// fresh store = "restart"; no connector, no network
		IndexSnapshot snap = new FileIndexStore(root, P).openCurrent().get();
		SearchResult r = new FuzzySearchEngine().search(SearchQuery.of("custdet"), List.of(snap.artifacts()),
				CancellationToken.NONE);
		assertEquals(1, r.items().size());
		assertEquals("getCustomerDetails", r.items().get(0).record().name());
	}

	@Test
	void largeIndexLoadsQuickly() throws Exception {
		int n = 200_000;
		FileIndexStore store = new FileIndexStore(root, P);
		long t0 = System.nanoTime();
		try (IndexGeneration g = store.beginGeneration()) {
			List<ArtifactRecord> batch = new ArrayList<>();
			for (int i = 0; i < n; i++) {
				batch.add(ArtifactRecord.builder(new ArtifactId(P, "Pkg" + (i % 100), "com.comp.area" + (i % 50) + ".sub:service" + i),
						"service" + i).namespace("com.comp.area" + (i % 50) + ".sub").type(ArtifactType.SERVICE_FLOW)
						.build());
				if (batch.size() == 5000) {
					g.addArtifacts(batch);
					batch.clear();
				}
			}
			g.addArtifacts(batch);
			g.commit(report(ScanStatus.SUCCESS, List.of(ok("Pkg0", 1)), List.of()));
		}
		long writeMs = (System.nanoTime() - t0) / 1_000_000;
		long size = Files.size(genFile(P, 1));
		long t1 = System.nanoTime();
		IndexSnapshot s = new FileIndexStore(root, P).openCurrent().get();
		long loadMs = (System.nanoTime() - t1) / 1_000_000;
		assertEquals(n, s.artifacts().size());
		System.out.println("[perf] index " + n + " records: write+verify " + writeMs + " ms, cold load " + loadMs
				+ " ms, file " + size / 1024 + " KiB (this machine only)");
		assertTrue(loadMs < 30_000, "cold load took " + loadMs + " ms");
	}

	private static ScanReport reportFp(ScanStatus status, List<PackageScanResult> results, String fingerprint) {
		return new ScanReport(P, status, Instant.parse("2024-01-01T00:00:00Z"), Instant.parse("2024-01-01T00:00:05Z"),
				results, List.of(), List.of(), fingerprint);
	}

	private static Set<String> twoPackageGeneration(FileIndexStore store, String fingerprint) throws IOException {
		try (IndexGeneration g = store.beginGeneration()) {
			g.addPackage(new PackageInfo("A", "", true, null, null));
			g.addPackage(new PackageInfo("B", "", true, null, null));
			g.addArtifacts(List.of(rec(P, "A", "one"), rec(P, "B", "one")));
			g.commit(reportFp(ScanStatus.SUCCESS, List.of(ok("A", 1), ok("B", 1)), fingerprint));
		}
		return names(store.openCurrent().get());
	}

	@Test
	void fingerprintRoundTripsAndOldReportsWithoutOneStillLoad() throws Exception {
		FileIndexStore store = new FileIndexStore(root, P);
		twoPackageGeneration(store, "https://a:5555");
		assertEquals("https://a:5555",
				new FileIndexStore(root, P).openCurrent().get().report().get().serverFingerprint());
		try (IndexGeneration g = store.beginGeneration()) {
			g.addArtifacts(List.of(rec(P, "A", "one")));
			g.commit(report(ScanStatus.SUCCESS, List.of(ok("A", 1)), List.of()));
		}
		assertEquals("", new FileIndexStore(root, P).openCurrent().get().report().get().serverFingerprint());
	}

	@Test
	void nothingIsCarriedOverFromAnotherServer() throws Exception {
		FileIndexStore store = new FileIndexStore(root, P);
		twoPackageGeneration(store, "http://old:1");
		try (IndexGeneration g = store.beginGeneration()) {
			g.addArtifacts(List.of(rec(P, "A", "fresh")));
			g.commit(reportFp(ScanStatus.PARTIAL, List.of(ok("A", 1), res("B", ScanStatus.FAILED, 0)), "http://new:1"));
		}
		assertEquals(Set.of("A/fresh"), names(store.openCurrent().get()));
	}

	@Test
	void carryOverStillHappensForTheSameOrAnUnknownFingerprint() throws Exception {
		FileIndexStore store = new FileIndexStore(root, P);
		twoPackageGeneration(store, "http://same:1");
		try (IndexGeneration g = store.beginGeneration()) {
			g.addArtifacts(List.of(rec(P, "A", "fresh")));
			g.commit(reportFp(ScanStatus.PARTIAL, List.of(ok("A", 1), res("B", ScanStatus.FAILED, 0)), "http://same:1"));
		}
		assertEquals(Set.of("A/fresh", "B/one"), names(store.openCurrent().get()));
		// previous generation without a fingerprint (written by an older build) is trusted
		FileIndexStore legacy = new FileIndexStore(root.resolve("legacy"), P);
		twoPackageGeneration(legacy, "");
		try (IndexGeneration g = legacy.beginGeneration()) {
			g.addArtifacts(List.of(rec(P, "A", "fresh")));
			g.commit(reportFp(ScanStatus.PARTIAL, List.of(ok("A", 1), res("B", ScanStatus.FAILED, 0)), "http://x:1"));
		}
		assertEquals(Set.of("A/fresh", "B/one"), names(legacy.openCurrent().get()));
	}

	@Test
	void firstWrittenDuplicateWinsSoFreshRecordsBeatCarriedOnes() throws Exception {
		FileIndexStore store = new FileIndexStore(root, P);
		try (IndexGeneration g = store.beginGeneration()) {
			g.addArtifacts(List.of(rec(P, "A", "one").toBuilder().description("fresh").build()));
			g.addArtifacts(List.of(rec(P, "A", "one").toBuilder().description("old").build()));
			g.commit(report(ScanStatus.SUCCESS, List.of(ok("A", 1)), List.of()));
		}
		IndexSnapshot s = new FileIndexStore(root, P).openCurrent().get();
		assertEquals(1, s.artifacts().size());
		assertEquals("fresh", s.artifacts().get(new ArtifactId(P, "A", "ns.a:one")).get().description());
	}

	@Test
	void failingToPruneAnOldGenerationNeverFailsACommittedScan() throws Exception {
		if (!java.nio.file.FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
			return; // needs POSIX permissions to make a generation undeletable
		}
		FileIndexStore store = new FileIndexStore(root, P);
		commitSimple(store, P, "PkgA", 1);
		commitSimple(store, P, "PkgA", 2);
		Path gen1 = root.resolve(P).resolve("gen-1");
		java.util.Set<java.nio.file.attribute.PosixFilePermission> ro = java.nio.file.attribute.PosixFilePermissions
				.fromString("r-xr-xr-x");
		Files.setPosixFilePermissions(gen1, ro);
		try {
			if (Files.isWritable(gen1)) {
				return; // running with privileges that ignore modes (root)
			}
			// gen 3 commits; pruning gen-1 fails (directory is read-only) but the scan is still a success
			assertEquals(3, commitSimple(store, P, "PkgA", 3));
			assertTrue(Files.exists(gen1.resolve("index.dat")));
			assertEquals(3, new FileIndexStore(root, P).openCurrent().get().artifacts().size());
			Files.setPosixFilePermissions(gen1, java.nio.file.attribute.PosixFilePermissions.fromString("rwxr-xr-x"));
			// the writer is usable again and the next commit prunes what the last one could not
			assertEquals(4, commitSimple(store, P, "PkgA", 4));
			assertFalse(Files.exists(gen1));
		} finally {
			if (Files.exists(gen1)) {
				Files.setPosixFilePermissions(gen1, java.nio.file.attribute.PosixFilePermissions.fromString("rwxr-xr-x"));
			}
		}
	}

	@Test
	void indexFilesAndDirectoriesAreOwnerOnlyWhereSupported() throws Exception {
		if (!java.nio.file.FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
			return; // nothing to check on this platform
		}
		Path cache = root.resolve("cache-root");
		FileIndexStore store = new FileIndexStore(cache, P);
		long gen = commitSimple(store, P, "PkgA", 2);
		commitSimple(store, P, "PkgA", 3);
		java.util.Set<java.nio.file.attribute.PosixFilePermission> none = java.util.EnumSet
				.of(java.nio.file.attribute.PosixFilePermission.OWNER_READ,
						java.nio.file.attribute.PosixFilePermission.OWNER_WRITE,
						java.nio.file.attribute.PosixFilePermission.OWNER_EXECUTE);
		try (Stream<Path> s = Files.walk(cache.resolve(P))) {
			for (Path p : (Iterable<Path>) s::iterator) {
				java.util.Set<java.nio.file.attribute.PosixFilePermission> perms = Files.getPosixFilePermissions(p);
				assertTrue(none.containsAll(perms), p + " has " + perms);
				if (Files.isRegularFile(p)) {
					assertFalse(perms.contains(java.nio.file.attribute.PosixFilePermission.OWNER_EXECUTE), p + "");
				}
			}
		}
		assertTrue(gen > 0);
	}
}
