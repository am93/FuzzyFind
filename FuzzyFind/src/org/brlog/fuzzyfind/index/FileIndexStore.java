package org.brlog.fuzzyfind.index;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.brlog.fuzzyfind.model.ArtifactId;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.PackageInfo;
import org.brlog.fuzzyfind.model.PackageScanResult;
import org.brlog.fuzzyfind.model.ScanReport;
import org.brlog.fuzzyfind.model.ScanStatus;

/**
 * File based {@link IndexStore} for ONE profile. Layout (see {@link CacheLocator}): {@code <root>/<profile>/gen-N/index.dat}
 * plus a {@code CURRENT} pointer. A generation is written to {@code tmp-N/}, fsynced, re-read and checksum verified,
 * renamed to {@code gen-N} and only then made current by an atomic rewrite of {@code CURRENT}. The newest generation
 * and one predecessor are kept; everything older is deleted after a successful commit. Corrupt, torn, unknown-version
 * or unmigratable files are skipped, falling back to the next older valid generation. No credentials are stored (the
 * model has none). Format: {@code docs/INDEX-FORMAT.md}.
 */
public final class FileIndexStore implements IndexStore {

	private static final Pattern GEN_DIR = Pattern.compile("gen-(\\d+)");

	private final String profileId;
	private final CacheLocator locator;
	private final Path profileDir;
	private final List<IndexMigrator> migrators;
	private final ReentrantLock lock = new ReentrantLock();
	private final AtomicBoolean writerOpen = new AtomicBoolean();
	private Cached cached;
	private long highestSeen;

	/**
	 * @param cacheRoot plug-in cache root (see {@code Activator#cacheLocator()})
	 * @throws IllegalArgumentException if the profile id is not a safe path segment
	 */
	public FileIndexStore(Path cacheRoot, String profileId) {
		this(cacheRoot, profileId, List.of());
	}

	public FileIndexStore(Path cacheRoot, String profileId, Collection<? extends IndexMigrator> migrators) {
		this.locator = new CacheLocator(cacheRoot);
		this.profileDir = locator.profileDir(profileId);
		this.profileId = profileId;
		this.migrators = List.copyOf(migrators);
	}

	@Override
	public String profileId() {
		return profileId;
	}

	// ------------------------------------------------------------------ reading

	@Override
	public Optional<IndexSnapshot> openCurrent() throws IOException {
		return Optional.ofNullable(current());
	}

	private StoredSnapshot current() throws IOException {
		lock.lock();
		try {
			if (!Files.isDirectory(profileDir)) {
				cached = null;
				return null;
			}
			long ptr = readPointer();
			Cached c = cached;
			if (c != null && ptr == c.generation && c.matchesDisk(genFile(ptr))) {
				return c.snapshot;
			}
			List<Long> order = new ArrayList<>();
			if (ptr > 0) {
				order.add(ptr);
			}
			for (long g : listGenerations()) {
				if (g != ptr) {
					order.add(g);
				}
			}
			for (long g : order) {
				highestSeen = Math.max(highestSeen, g);
				StoredSnapshot s = tryLoad(g);
				if (s != null) {
					Path f = genFile(g);
					cached = new Cached(g, s, Files.size(f), Files.getLastModifiedTime(f).toMillis());
					return s;
				}
			}
			cached = null;
			return null;
		} finally {
			lock.unlock();
		}
	}

	private StoredSnapshot tryLoad(long gen) {
		Path dir = profileDir.resolve("gen-" + gen);
		Path file = dir.resolve(IndexCodec.FILE_NAME);
		try {
			if (!Files.isRegularFile(file)) {
				return null;
			}
			int version = IndexCodec.peekVersion(file);
			Path source = file;
			Path migDir = null;
			if (version != CURRENT_VERSION) {
				List<IndexMigrator> chain = migrationChain(version);
				if (chain == null) {
					return null;
				}
				migDir = profileDir.resolve("mig-" + gen + "-" + System.nanoTime());
				copyDir(dir, migDir);
				for (IndexMigrator m : chain) {
					m.migrate(migDir);
					if (IndexCodec.peekVersion(migDir.resolve(IndexCodec.FILE_NAME)) != m.toVersion()) {
						throw new IOException("migrator did not produce version " + m.toVersion());
					}
				}
				source = migDir.resolve(IndexCodec.FILE_NAME);
			}
			try {
				IndexCodec.Loaded l = IndexCodec.read(source, CURRENT_VERSION);
				if (!profileId.equals(l.profileId) || l.generation != gen) {
					return null;
				}
				if (migDir != null) {
					try {
						atomicMove(source, file);
					} catch (IOException e) {
						// best effort: the migrated data is still served from memory
					}
				}
				return new StoredSnapshot(l, version);
			} finally {
				if (migDir != null) {
					deleteRecursively(migDir);
				}
			}
		} catch (IOException | RuntimeException e) {
			return null; // corrupt, torn or unmigratable: skip, caller falls back to an older generation
		}
	}

	private List<IndexMigrator> migrationChain(int from) {
		if (from > CURRENT_VERSION || from < 0) {
			return null;
		}
		List<IndexMigrator> chain = new ArrayList<>();
		int v = from;
		while (v < CURRENT_VERSION) {
			IndexMigrator next = null;
			for (IndexMigrator m : migrators) {
				if (m.fromVersion() == v && m.toVersion() > v && m.toVersion() <= CURRENT_VERSION) {
					next = m;
					break;
				}
			}
			if (next == null) {
				return null;
			}
			chain.add(next);
			v = next.toVersion();
		}
		return chain;
	}

	// ------------------------------------------------------------------ writing

	@Override
	public IndexGeneration beginGeneration() throws IOException {
		if (!writerOpen.compareAndSet(false, true)) {
			throw new IllegalStateException("another generation is already being written for " + profileId);
		}
		boolean ok = false;
		try {
			lock.lock();
			try {
				OwnerOnly.createDirectories(profileDir);
				cleanupTemp();
				long ptr = readPointer();
				long max = Math.max(highestSeen, ptr);
				for (long g : listGenerations()) {
					max = Math.max(max, g);
				}
				long number = max + 1;
				Path tmp = locator.tempGenerationDir(profileId, number);
				deleteRecursively(tmp);
				OwnerOnly.createDirectory(tmp);
				GenerationWriter w = new GenerationWriter(number, tmp);
				ok = true;
				return w;
			} finally {
				lock.unlock();
			}
		} finally {
			if (!ok) {
				writerOpen.set(false);
			}
		}
	}

	@Override
	public void deleteAll() throws IOException {
		lock.lock();
		try {
			cached = null;
			highestSeen = 0;
			deleteRecursively(profileDir);
		} finally {
			lock.unlock();
		}
	}

	private void cleanupTemp() throws IOException {
		try (DirectoryStream<Path> ds = Files.newDirectoryStream(profileDir)) {
			for (Path p : ds) {
				String n = p.getFileName().toString();
				if (n.startsWith("tmp-") || n.startsWith("mig-") || n.equals(CacheLocator.CURRENT_POINTER_FILE + ".tmp")) {
					deleteRecursively(p);
				}
			}
		}
	}

	/**
	 * Swap-in step of a commit: rename directory, atomically rewrite the pointer. Once the pointer has been replaced the
	 * generation IS committed, so nothing after that point may throw (cache refresh is best effort).
	 */
	private StoredSnapshot publish(long number, Path tmpDir, StoredSnapshot verified) throws IOException {
		lock.lock();
		try {
			Path gen = locator.generationDir(profileId, number);
			deleteRecursively(gen);
			forceDirectory(tmpDir);
			atomicMove(tmpDir, gen);
			forceDirectory(profileDir);
			Path ptmp = profileDir.resolve(CacheLocator.CURRENT_POINTER_FILE + ".tmp");
			OwnerOnly.createFile(ptmp);
			try (FileChannel ch = FileChannel.open(ptmp, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
					StandardOpenOption.TRUNCATE_EXISTING)) {
				ch.write(java.nio.ByteBuffer.wrap((number + "\n").getBytes(StandardCharsets.US_ASCII)));
				ch.force(true);
			}
			atomicMove(ptmp, locator.currentPointer(profileId));
			// ---- committed from here on
			forceDirectory(profileDir);
			highestSeen = Math.max(highestSeen, number);
			try {
				Path f = genFile(number);
				cached = new Cached(number, verified, Files.size(f), Files.getLastModifiedTime(f).toMillis());
			} catch (IOException | RuntimeException e) {
				cached = null; // reloaded from disk on the next read
			}
			return verified;
		} finally {
			lock.unlock();
		}
	}

	/**
	 * Deletes generations older than the predecessor of {@code number}. Best effort: an undeletable old generation
	 * (open handle, permissions, antivirus on Windows) is retried by the next commit and must never fail a scan whose
	 * result is already current.
	 */
	private void pruneOldGenerations(long number) {
		lock.lock();
		try {
			for (long g : listGenerations()) {
				if (g < number - 1) {
					try {
						deleteRecursively(locator.generationDir(profileId, g));
					} catch (IOException | RuntimeException e) {
						// keep going; nothing sensitive to report
					}
				}
			}
		} catch (IOException | RuntimeException e) {
			// listing failed: try again after the next commit
		} finally {
			lock.unlock();
		}
	}

	private Path genFile(long gen) {
		return profileDir.resolve("gen-" + gen).resolve(IndexCodec.FILE_NAME);
	}

	private long readPointer() {
		try {
			String s = Files.readString(locator.currentPointer(profileId), StandardCharsets.US_ASCII).trim();
			long v = Long.parseLong(s);
			return v > 0 ? v : -1;
		} catch (IOException | RuntimeException e) {
			return -1;
		}
	}

	/** Generation numbers found on disk, newest first. */
	private List<Long> listGenerations() throws IOException {
		List<Long> l = new ArrayList<>();
		if (!Files.isDirectory(profileDir)) {
			return l;
		}
		try (DirectoryStream<Path> ds = Files.newDirectoryStream(profileDir)) {
			for (Path p : ds) {
				Matcher m = GEN_DIR.matcher(p.getFileName().toString());
				if (m.matches()) {
					try {
						l.add(Long.parseLong(m.group(1)));
					} catch (NumberFormatException e) {
						// ignore absurd names
					}
				}
			}
		}
		l.sort(Comparator.reverseOrder());
		return l;
	}

	/** Attempts for a rename that fails transiently (Windows: AccessDenied while a scanner/indexer holds the file). */
	private static final int MOVE_ATTEMPTS = 5;

	private static void atomicMove(Path from, Path to) throws IOException {
		long backoff = 20;
		for (int attempt = 1;; attempt++) {
			try {
				Files.move(from, to, StandardCopyOption.ATOMIC_MOVE);
				return;
			} catch (AtomicMoveNotSupportedException e) {
				Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
				return;
			} catch (NoSuchFileException e) {
				throw e; // retrying cannot help
			} catch (IOException e) {
				if (attempt >= MOVE_ATTEMPTS) {
					throw e;
				}
				try {
					Thread.sleep(backoff);
				} catch (InterruptedException ie) {
					Thread.currentThread().interrupt();
					throw e;
				}
				backoff *= 2;
			}
		}
	}

	private static void forceDirectory(Path dir) {
		try (FileChannel ch = FileChannel.open(dir, StandardOpenOption.READ)) {
			ch.force(true);
		} catch (IOException | RuntimeException e) {
			// not supported on every platform (e.g. Windows); the file itself was fsynced
		}
	}

	private static void copyDir(Path from, Path to) throws IOException {
		OwnerOnly.createDirectories(to);
		try (DirectoryStream<Path> ds = Files.newDirectoryStream(from)) {
			for (Path p : ds) {
				if (Files.isRegularFile(p)) {
					Path target = to.resolve(p.getFileName().toString());
					Files.copy(p, target);
					OwnerOnly.restrictFile(target);
				}
			}
		}
	}

	static void deleteRecursively(Path p) throws IOException {
		if (!Files.exists(p, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
			return;
		}
		if (Files.isDirectory(p, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
			try (DirectoryStream<Path> ds = Files.newDirectoryStream(p)) {
				for (Path c : ds) {
					deleteRecursively(c);
				}
			}
		}
		Files.deleteIfExists(p);
	}

	private static final class Cached {
		final long generation;
		final StoredSnapshot snapshot;
		final long size;
		final long mtime;

		Cached(long generation, StoredSnapshot snapshot, long size, long mtime) {
			this.generation = generation;
			this.snapshot = snapshot;
			this.size = size;
			this.mtime = mtime;
		}

		boolean matchesDisk(Path file) {
			try {
				return Files.size(file) == size && Files.getLastModifiedTime(file).toMillis() == mtime;
			} catch (IOException e) {
				return false;
			}
		}
	}

	// ------------------------------------------------------------------ generation writer

	private final class GenerationWriter implements IndexGeneration {
		private final long number;
		private final Path tmpDir;
		private final IndexCodec.Writer out;
		private final Map<String, PackageInfo> packages = new LinkedHashMap<>();
		private final Map<String, int[]> counts = new HashMap<>();
		private final LongSet added = new LongSet();
		private boolean finished;

		GenerationWriter(long number, Path tmpDir) throws IOException {
			this.number = number;
			this.tmpDir = tmpDir;
			this.out = new IndexCodec.Writer(tmpDir.resolve(IndexCodec.FILE_NAME), CURRENT_VERSION, number, profileId,
					Instant.now());
		}

		@Override
		public long number() {
			return number;
		}

		@Override
		public void addPackage(PackageInfo info) throws IOException {
			ensureOpen();
			packages.put(info.name(), Objects.requireNonNull(info, "info"));
		}

		@Override
		public void addArtifacts(Collection<ArtifactRecord> records) throws IOException {
			ensureOpen();
			for (ArtifactRecord r : records) {
				ArtifactId id = r.id();
				if (!profileId.equals(id.profileId())) {
					throw new IllegalArgumentException("record belongs to profile " + id.profileId() + ", store is "
							+ profileId);
				}
				out.writeRecord(r);
				counts.computeIfAbsent(id.packageName(), k -> new int[1])[0]++;
				added.add(key(id));
			}
		}

		@Override
		public IndexSnapshot commit(ScanReport report) throws IOException {
			ensureOpen();
			Objects.requireNonNull(report, "report");
			if (!report.status().isCommittable() || !profileId.equals(report.profileId())) {
				abort();
				throw new IllegalStateException(
						"report is not committable (status " + report.status() + ", profile " + report.profileId() + ")");
			}
			try {
				carryOver(report);
				for (PackageInfo p : packages.values()) {
					out.writePackage(p);
				}
				out.finish(report, packages.size());
				IndexCodec.Loaded l = IndexCodec.read(tmpDir.resolve(IndexCodec.FILE_NAME), CURRENT_VERSION);
				StoredSnapshot published = publish(number, tmpDir, new StoredSnapshot(l, CURRENT_VERSION));
				// committed: mark the writer finished BEFORE pruning so no later failure can abort/undo it
				finished = true;
				writerOpen.set(false);
				pruneOldGenerations(number);
				return published;
			} catch (IOException | RuntimeException e) {
				abort();
				throw e;
			}
		}

		@Override
		public void abort() {
			if (finished) {
				return;
			}
			finished = true;
			try {
				out.close();
			} catch (IOException e) {
				// nothing to do
			}
			try {
				deleteRecursively(tmpDir);
			} catch (IOException e) {
				// leftover tmp dirs are removed by the next beginGeneration
			}
			writerOpen.set(false);
		}

		@Override
		public void close() {
			abort();
		}

		private void ensureOpen() {
			if (finished) {
				throw new IllegalStateException("generation already committed or aborted");
			}
		}

		/**
		 * Packages that scanned successfully replace their old artifacts wholesale. Only two kinds of packages get their
		 * previous artifacts copied (unless the new generation already has the same id, new wins): packages whose
		 * result is FAILED, and packages listed as skipped (disabled on the server) without a result. Packages in
		 * {@code excludedPackages} are neither: they vanish from the new generation. PARTIAL packages are
		 * NOT carried here: the scanner knows which folders it could not read and writes exactly the old records below
		 * them. Nothing is carried over when the previous generation came from a different server (fingerprint).
		 */
		private void carryOver(ScanReport report) throws IOException {
			StoredSnapshot prev = current();
			if (prev == null) {
				return;
			}
			if (prev.report != null && !prev.report.serverFingerprint().isEmpty()
					&& !report.serverFingerprint().isEmpty()
					&& !prev.report.serverFingerprint().equals(report.serverFingerprint())) {
				return;
			}
			Map<String, ScanStatus> status = new HashMap<>();
			for (PackageScanResult r : report.packageResults()) {
				status.put(r.packageName(), r.status());
			}
			Set<String> skipped = new HashSet<>(report.skippedPackages());
			for (ArtifactRecord r : prev.index.raw()) {
				if (!carries(r.id().packageName(), status, skipped) || added.contains(key(r.id()))
						|| org.brlog.fuzzyfind.model.ArtifactType.FOLDER.equals(r.type())) {
					continue; // folders (written by older builds) are not items and are not kept
				}
				out.writeRecord(r);
				added.add(key(r.id()));
			}
			for (PackageInfo p : prev.index.packages()) {
				if (carries(p.name(), status, skipped)) {
					packages.putIfAbsent(p.name(), p);
				}
			}
		}

		private boolean carries(String pkg, Map<String, ScanStatus> status, Set<String> skipped) {
			ScanStatus s = status.get(pkg);
			return s != null ? s == ScanStatus.FAILED : skipped.contains(pkg);
		}
	}

	// ------------------------------------------------------------------ immutable read side

	private static long key(ArtifactId id) {
		long h = 0xcbf29ce484222325L;
		String p = id.packageName();
		for (int i = 0; i < p.length(); i++) {
			h = (h ^ p.charAt(i)) * 0x100000001b3L;
		}
		h = (h ^ 0x1F) * 0x100000001b3L;
		String q = id.qualifiedName();
		for (int i = 0; i < q.length(); i++) {
			h = (h ^ q.charAt(i)) * 0x100000001b3L;
		}
		return h;
	}

	/** Minimal open-addressing set of longs (0 is mapped to 1). */
	private static final class LongSet {
		private long[] t = new long[1024];
		private int n;

		void add(long v) {
			if (v == 0) {
				v = 1;
			}
			if (n * 2 >= t.length) {
				grow();
			}
			int m = t.length - 1;
			int i = mix(v) & m;
			while (t[i] != 0) {
				if (t[i] == v) {
					return;
				}
				i = (i + 1) & m;
			}
			t[i] = v;
			n++;
		}

		boolean contains(long v) {
			if (v == 0) {
				v = 1;
			}
			int m = t.length - 1;
			int i = mix(v) & m;
			while (t[i] != 0) {
				if (t[i] == v) {
					return true;
				}
				i = (i + 1) & m;
			}
			return false;
		}

		private static int mix(long v) {
			v ^= v >>> 33;
			v *= 0xff51afd7ed558ccdL;
			v ^= v >>> 33;
			return (int) v;
		}

		private void grow() {
			long[] old = t;
			t = new long[old.length * 2];
			n = 0;
			for (long v : old) {
				if (v != 0) {
					add(v);
				}
			}
		}
	}

	private static final class StoredSnapshot implements IndexSnapshot {
		private final long generation;
		private final int schemaVersion;
		private final Instant createdAt;
		private final ScanReport report;
		private final StoredIndex index;

		StoredSnapshot(IndexCodec.Loaded l, int schemaVersion) {
			this.generation = l.generation;
			this.schemaVersion = schemaVersion;
			this.createdAt = l.createdAt;
			this.report = l.report;
			this.index = new StoredIndex(l.profileId, l.records, l.packages);
		}

		@Override
		public long generation() {
			return generation;
		}

		/** Version the generation was originally written with (before any migration). */
		@Override
		public int schemaVersion() {
			return schemaVersion;
		}

		@Override
		public Instant createdAt() {
			return createdAt;
		}

		@Override
		public Optional<ScanReport> report() {
			return Optional.ofNullable(report);
		}

		@Override
		public ArtifactIndex artifacts() {
			return index;
		}

		@Override
		public void close() {
			// data is held in memory; nothing to release and never deletes the generation
		}
	}

	private static final class StoredIndex implements ArtifactIndex {
		private final String profileId;
		private final ArtifactRecord[] records;
		private final List<PackageInfo> packages;

		StoredIndex(String profileId, ArtifactRecord[] records, List<PackageInfo> packages) {
			this.profileId = profileId;
			this.records = records;
			this.packages = Collections.unmodifiableList(new ArrayList<>(packages));
		}

		@Override
		public String profileId() {
			return profileId;
		}

		@Override
		public int size() {
			return records.length;
		}

		@Override
		public Optional<ArtifactRecord> get(ArtifactId id) {
			int lo = 0;
			int hi = records.length - 1;
			while (lo <= hi) {
				int mid = (lo + hi) >>> 1;
				int c = records[mid].id().compareTo(id);
				if (c < 0) {
					lo = mid + 1;
				} else if (c > 0) {
					hi = mid - 1;
				} else {
					return Optional.of(records[mid]);
				}
			}
			return Optional.empty();
		}

		@Override
		public List<PackageInfo> packages() {
			return packages;
		}

		@Override
		public Iterator<ArtifactRecord> iterator() {
			return new Iterator<>() {
				private int i;

				@Override
				public boolean hasNext() {
					return i < records.length;
				}

				@Override
				public ArtifactRecord next() {
					if (i >= records.length) {
						throw new NoSuchElementException();
					}
					return records[i++];
				}
			};
		}

		ArtifactRecord[] raw() {
			return records;
		}
	}
}
