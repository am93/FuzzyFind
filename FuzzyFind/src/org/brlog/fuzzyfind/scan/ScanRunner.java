package org.brlog.fuzzyfind.scan;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.brlog.fuzzyfind.connector.CancellationToken;
import org.brlog.fuzzyfind.connector.CredentialScrubber;
import org.brlog.fuzzyfind.connector.CredentialsProvider;
import org.brlog.fuzzyfind.connector.IsConnector;
import org.brlog.fuzzyfind.connector.IsConnectorFactory;
import org.brlog.fuzzyfind.connector.ScanTrace;
import org.brlog.fuzzyfind.discovery.ArtifactDiscoverer;
import org.brlog.fuzzyfind.discovery.DiscoveryListener;
import org.brlog.fuzzyfind.discovery.DiscoveryResult;
import org.brlog.fuzzyfind.discovery.PackageOutcome;
import org.brlog.fuzzyfind.exclusion.ExclusionEntry;
import org.brlog.fuzzyfind.exclusion.PackageExclusions;
import org.brlog.fuzzyfind.index.IndexGeneration;
import org.brlog.fuzzyfind.index.IndexSnapshot;
import org.brlog.fuzzyfind.index.IndexStore;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.ArtifactType;
import org.brlog.fuzzyfind.model.PackageInfo;
import org.brlog.fuzzyfind.model.PackageScanResult;
import org.brlog.fuzzyfind.model.ScanReport;
import org.brlog.fuzzyfind.model.ScanStatus;
import org.brlog.fuzzyfind.model.ServerProfile;

/**
 * Core of a scan, free of Eclipse dependencies: connector -> discovery -> new index generation -> commit or abort.
 * The commit happens only when the final status {@link ScanStatus#isCommittable()} and the scan was not cancelled;
 * otherwise the generation is aborted and the previous index stays current.
 *
 * <p>Previous data is kept for packages that could not be (fully) read. The scanner is the single authority for
 * PARTIAL packages: for a FAILED package all previous artifacts of that package are copied into the new generation,
 * for a PARTIAL package those below the unreadable folders are (fresh records always win over old ones with the same
 * id). The store itself carries over only FAILED packages and skipped (disabled) packages. Nothing is
 * carried over when the previous index was built from another server address (profile edited).
 *
 * <p>Excluded packages (the profile's list or a global regex, see {@link PackageExclusions}) are different: they get no
 * request at all, are not written into the new generation and their previous artifacts are DROPPED. The two guards
 * below are computed against the previous artifacts of the non-excluded packages only.
 *
 * <p>Guards against a "successful" scan that silently reads (almost) nothing, e.g. a proxy or login page answering
 * with JSON of an unknown shape or a permission change: a package that returns no artifacts although the previous
 * index had some keeps its previous artifacts and is reported PARTIAL; a scan that reads no artifacts at all, or
 * whose written artifact count is below 50% of the previous index when that had more than 100, is committed as
 * PARTIAL with an explanatory error (and, for the drop, the previous artifacts of the scanned packages are merged
 * in). Decision: PARTIAL, not FAILED, so the data that was read stays usable and the user is told why.
 *
 * <p>Memory: the previous snapshot is held (the store caches it anyway) plus one per-package grouping that is built
 * lazily and released before the commit.
 */
public final class ScanRunner {
	private final IsConnectorFactory connectorFactory;
	private final Supplier<ArtifactDiscoverer> discoverer;
	private final Supplier<List<ExclusionEntry>> globalExclusions;
	/** Request trace of the most recent scan per profile (in memory only; also kept for FAILED / cancelled scans). */
	private final Map<String, ScanTrace> traces = new java.util.concurrent.ConcurrentHashMap<>();

	public ScanRunner(IsConnectorFactory connectorFactory, ArtifactDiscoverer discoverer) {
		this(connectorFactory, discoverer, List::of);
	}

	/** @param discoverer created at the start of every scan, so option changes in the preferences apply to the next scan */
	public ScanRunner(IsConnectorFactory connectorFactory, Supplier<ArtifactDiscoverer> discoverer,
			Supplier<List<ExclusionEntry>> globalExclusions) {
		this.connectorFactory = connectorFactory;
		this.discoverer = discoverer;
		this.globalExclusions = globalExclusions == null ? List::of : globalExclusions;
	}

	/**
	 * @param globalExclusions the global exclusion regexes, read at the start of every scan (so preference changes
	 *                         apply to the next scan); the profile's explicit list is always added
	 */
	public ScanRunner(IsConnectorFactory connectorFactory, ArtifactDiscoverer discoverer,
			Supplier<List<ExclusionEntry>> globalExclusions) {
		this.connectorFactory = connectorFactory;
		this.discoverer = () -> discoverer;
		this.globalExclusions = globalExclusions == null ? List::of : globalExclusions;
	}

	/** Rendered request trace of the last scan of the profile (see {@link ScanTrace}), if one ran in this session. */
	public java.util.Optional<String> lastTrace(String profileId) {
		ScanTrace t = traces.get(profileId);
		return t == null || t.size() == 0 ? java.util.Optional.empty() : java.util.Optional.of(t.render());
	}

	/** Never throws; every outcome is a {@link ScanReport}. */
	public ScanReport run(ServerProfile profile, CredentialsProvider credentials, IndexStore store,
			CancellationToken cancel, Consumer<ScanProgress> progress) {
		Instant started = Instant.now();
		IsConnector connector = null;
		IndexSnapshot previous = null;
		IndexGeneration generation = null;
		try {
			ScanTrace trace = new ScanTrace();
			traces.put(profile.id(), trace);
			connector = connectorFactory.create(profile, credentials, trace);
			try {
				previous = store.openCurrent().orElse(null);
			} catch (IOException e) {
				previous = null; // unreadable cache: rebuild from scratch
			}
			String fingerprint = ScanReport.fingerprintOf(profile);
			List<String> notes = new ArrayList<>();
			IndexSnapshot carrySource = previous;
			if (previous != null) {
				String old = previous.report().map(ScanReport::serverFingerprint).orElse("");
				if (!old.isEmpty() && !old.equals(fingerprint)) {
					carrySource = null; // other server behind this profile: its artifacts do not belong here
					notes.add("The previous index was built from a different server address; nothing was carried over from it.");
				}
			}
			PackageExclusions exclusions;
			try {
				exclusions = PackageExclusions.forProfile(globalExclusions.get(), profile);
			} catch (RuntimeException e) {
				exclusions = PackageExclusions.forProfile(List.of(), profile);
				notes.add("The global exclusion patterns could not be read and were not applied: " + e.getClass().getSimpleName());
			}
			try {
				generation = store.beginGeneration();
			} catch (IllegalStateException e) {
				return failed(profile, started,
						"Another write to this profile's index is in progress (for example a cache purge); try again in a moment.");
			}
			Writer writer = new Writer(profile, generation, carrySource, progress);
			progress.accept(new ScanProgress(profile.id(), "", 0, 0, 0));
			DiscoveryResult r = discoverer.get().discover(connector, profile, exclusions, cancel, writer);
			if (writer.failure != null) {
				throw writer.failure;
			}
			ScanStatus status = r.status();
			List<String> errors = new ArrayList<>(r.errors());
			errors.addAll(notes);
			if (status.isCommittable() && cancel.isCancelled()) {
				status = ScanStatus.CANCELLED;
			}
			boolean degrade = false;
			if (status.isCommittable()) {
				for (Map.Entry<String, String> e : writer.suspects.entrySet()) {
					errors.add("Package '" + e.getKey() + "' returned no artifacts although the previous index had "
							+ e.getValue() + " artifact(s); the previous artifacts were kept (wrong response, proxy or lost permissions?).");
					degrade = true;
				}
				int previousTotal = writer.previousTotal(); // previous artifacts of NON-excluded packages only
				if (writer.found == 0 && writer.suspects.isEmpty() && !r.packageResults().isEmpty()) {
					errors.add("The scan read no artifacts at all; check the server address, credentials and permissions.");
					degrade = true;
				} else if (previousTotal > 100 && (long) writer.written * 2 < previousTotal) {
					List<String> scanned = new ArrayList<>();
					for (PackageScanResult p : r.packageResults()) {
						scanned.add(p.packageName());
					}
					int freshWritten = writer.written;
					writer.carryAll(scanned);
					errors.add("The artifact count dropped from " + previousTotal + " to " + freshWritten
							+ " (below 50%); the previous artifacts of the scanned packages were kept as well.");
					degrade = true;
				}
				if (writer.failure != null) {
					throw writer.failure;
				}
				if (degrade && status == ScanStatus.SUCCESS) {
					status = ScanStatus.PARTIAL;
				}
			}
			writer.release();
			ScanReport report = new ScanReport(profile.id(), status, started, Instant.now(), writer.annotate(r),
					r.skippedPackages(), scrub(errors), fingerprint, r.excludedPackages());
			if (status.isCommittable()) {
				try {
					generation.commit(report);
				} catch (IOException e) {
					generation.abort();
					return failed(profile, started, "Could not write the index: " + e.getMessage());
				}
			} else {
				generation.abort();
			}
			return report;
		} catch (UncheckedIOException e) {
			return failed(profile, started, "Could not write the index: " + e.getCause().getMessage());
		} catch (IOException e) {
			return failed(profile, started, "Could not open a new index generation: " + e.getMessage());
		} catch (RuntimeException e) {
			return failed(profile, started, "Unexpected error: " + e.getClass().getSimpleName() + ": " + e.getMessage());
		} finally {
			if (generation != null) {
				generation.close();
			}
			if (previous != null) {
				previous.close();
			}
			if (connector != null) {
				connector.close();
			}
		}
	}

	private static List<String> scrub(List<String> in) {
		List<String> out = new ArrayList<>();
		for (String s : in) {
			out.add(CredentialScrubber.scrub(s));
		}
		return out;
	}

	private static ScanReport failed(ServerProfile profile, Instant started, String error) {
		List<String> errors = new ArrayList<>();
		errors.add(CredentialScrubber.scrub(error));
		return new ScanReport(profile.id(), ScanStatus.FAILED, started, Instant.now(), new ArrayList<>(),
				new ArrayList<>(), errors);
	}

	/** Streams discovery results into the generation and carries previous data forward. */
	private static final class Writer implements DiscoveryListener {
		private final ServerProfile profile;
		private final IndexGeneration generation;
		private final IndexSnapshot previous;
		private final Consumer<ScanProgress> progress;
		private final Map<String, String> keptNotes = new HashMap<>();
		private final Set<String> carried = new HashSet<>();
		private final Set<String> excluded = new HashSet<>();
		private final Map<String, Map<String, ArtifactRecord>> previousIndex = new HashMap<>();
		/** Packages that scanned SUCCESS with zero artifacts although the previous index had some: name -> old count. */
		final Map<String, String> suspects = new LinkedHashMap<>();
		private Map<String, List<ArtifactRecord>> previousByPackage;
		private int total;
		/** Artifacts read in this scan. */
		int found;
		/** Artifacts written (read plus carried over). */
		int written;
		RuntimeException failure;

		Writer(ServerProfile profile, IndexGeneration generation, IndexSnapshot previous,
				Consumer<ScanProgress> progress) {
			this.profile = profile;
			this.generation = generation;
			this.previous = previous;
			this.progress = progress;
		}

		@Override
		public void packagesListed(int toScan, int skipped) {
			total = toScan;
			emit("", 0);
		}

		@Override
		public void packageSkipped(PackageInfo info, String reason) {
			write(() -> generation.addPackage(info));
		}

		@Override
		public void packageExcluded(PackageInfo info, String reason) {
			excluded.add(info.name()); // deliberately NOT added to the generation: it leaves the index
		}

		@Override
		public void typesResolving(PackageInfo info, int done, int totalTypes) {
			try {
				progress.accept(new ScanProgress(profile.id(), info.name(), doneCounter, total, found, done, totalTypes));
			} catch (RuntimeException ignore) {
				// progress consumers must not break a scan
			}
		}

		@Override
		public Optional<ArtifactRecord> previousRecord(String packageName, String qualifiedName) {
			if (previous == null) {
				return Optional.empty();
			}
			Map<String, ArtifactRecord> m = previousIndex.get(packageName);
			if (m == null) {
				m = new HashMap<>();
				for (ArtifactRecord r : previousFor(packageName)) {
					m.put(r.id().qualifiedName(), r);
				}
				previousIndex.put(packageName, m);
			}
			return Optional.ofNullable(m.get(qualifiedName));
		}

		@Override
		public void packageStarted(PackageInfo info, int done, int totalPackages) {
			emit(info.name(), done);
		}

		@Override
		public void packageFinished(PackageOutcome o) {
			String name = o.info().name();
			List<ArtifactRecord> toWrite = new ArrayList<>(o.records());
			boolean keepAll = o.status() == ScanStatus.FAILED;
			if (o.status() == ScanStatus.SUCCESS && o.records().isEmpty()) {
				List<ArtifactRecord> had = previousFor(name);
				if (!had.isEmpty()) {
					keepAll = true; // a package does not normally become empty: do not trust it
					suspects.put(name, String.valueOf(had.size()));
				}
			}
			int kept = 0;
			if (keepAll || o.status() == ScanStatus.PARTIAL) {
				List<ArtifactRecord> old = previousFor(name);
				if (!old.isEmpty()) {
					// fresh records win: never append an old record whose id was read in this scan
					Set<String> fresh = new HashSet<>();
					for (ArtifactRecord r : o.records()) {
						fresh.add(r.id().qualifiedName());
					}
					for (ArtifactRecord rec : old) {
						if (!fresh.contains(rec.id().qualifiedName())
								&& (keepAll || under(rec, o.skippedNamespaces()))) {
							toWrite.add(rec);
							kept++;
						}
					}
				}
				if (keepAll || kept > 0) {
					carried.add(name);
				}
			}
			if (kept > 0) {
				keptNotes.put(name, "kept " + kept + " artifact(s) from the previous index");
			}
			write(() -> {
				generation.addPackage(o.info());
				generation.addArtifacts(toWrite);
			});
			found += o.records().size();
			written += toWrite.size();
			emit(name, -1);
		}

		/** Adds notes to the package results; packages that were not trusted become PARTIAL. */
		List<PackageScanResult> annotate(DiscoveryResult r) {
			List<PackageScanResult> out = new ArrayList<>();
			for (PackageScanResult p : r.packageResults()) {
				String note = keptNotes.get(p.packageName());
				boolean suspect = suspects.containsKey(p.packageName());
				if (note == null && !suspect) {
					out.add(p);
				} else {
					String msg = p.message();
					if (suspect) {
						String s = "returned no artifacts, previous " + suspects.get(p.packageName()) + " kept";
						msg = msg.isEmpty() ? s : msg + "; " + s;
					} else if (note != null) {
						msg = msg.isEmpty() ? note : msg + "; " + note;
					}
					ScanStatus st = suspect && p.status() == ScanStatus.SUCCESS ? ScanStatus.PARTIAL : p.status();
					out.add(new PackageScanResult(p.packageName(), st, p.artifactCount(), p.durationMillis(), msg));
				}
			}
			return out;
		}

		int previousTotal() {
			if (previous == null) {
				return 0;
			}
			if (excluded.isEmpty()) {
				return previous.artifacts().size();
			}
			int n = 0;
			for (ArtifactRecord r : previous.artifacts()) {
				if (!excluded.contains(r.id().packageName())) {
					n++;
				}
			}
			return n;
		}

		/** Appends every previous artifact of the given packages not yet carried; duplicates lose to fresh records. */
		void carryAll(List<String> packageNames) {
			for (String name : packageNames) {
				if (carried.contains(name)) {
					continue;
				}
				List<ArtifactRecord> old = previousFor(name);
				if (!old.isEmpty()) {
					write(() -> generation.addArtifacts(old));
					written += old.size();
					carried.add(name);
				}
			}
		}

		void release() {
			previousByPackage = null;
			previousIndex.clear();
		}

		private int doneCounter;

		private void emit(String pkg, int done) {
			if (done >= 0) {
				doneCounter = done;
			} else {
				doneCounter++;
			}
			try {
				progress.accept(new ScanProgress(profile.id(), pkg, doneCounter, total, found));
			} catch (RuntimeException ignore) {
				// progress consumers must not break a scan
			}
		}

		private interface IoAction {
			void run() throws IOException;
		}

		private void write(IoAction a) {
			if (failure != null) {
				return;
			}
			try {
				a.run();
			} catch (IOException e) {
				failure = new UncheckedIOException(e);
			}
		}

		private List<ArtifactRecord> previousFor(String packageName) {
			if (previous == null) {
				return new ArrayList<>();
			}
			if (previousByPackage == null) {
				previousByPackage = new HashMap<>();
				for (ArtifactRecord r : previous.artifacts()) {
					previousByPackage.computeIfAbsent(r.id().packageName(), k -> new ArrayList<>()).add(r);
				}
			}
			List<ArtifactRecord> l = previousByPackage.get(packageName);
			return l == null ? new ArrayList<>() : l;
		}

		/** True if the record is a folder or leaf at or below one of the (dotted) namespaces. */
		private static boolean under(ArtifactRecord r, List<String> namespaces) {
			// scheduled tasks are not nodes: they belong where their service lives
			String qn = r.type().equals(org.brlog.fuzzyfind.model.ArtifactType.SCHEDULE)
					? r.extra().getOrDefault("service", r.id().qualifiedName())
					: r.id().qualifiedName();
			for (String ns : namespaces) {
				if (ns.isEmpty()) {
					return true;
				}
				if (qn.equals(ns) || qn.startsWith(ns + ".") || qn.startsWith(ns + ":")) {
					return true;
				}
			}
			return false;
		}
	}
}
