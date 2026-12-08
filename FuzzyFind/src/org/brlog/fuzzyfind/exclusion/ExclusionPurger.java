package org.brlog.fuzzyfind.exclusion;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BooleanSupplier;

import org.brlog.fuzzyfind.index.IndexGeneration;
import org.brlog.fuzzyfind.index.IndexSnapshot;
import org.brlog.fuzzyfind.index.IndexStore;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.PackageInfo;
import org.brlog.fuzzyfind.model.PackageScanResult;
import org.brlog.fuzzyfind.model.ScanReport;
import org.brlog.fuzzyfind.model.ScanStatus;

/**
 * Removes artifacts of excluded packages from the CURRENT index without a scan, by writing a new generation through
 * the normal {@link IndexStore} API (so readers keep seeing the old generation until the atomic swap, and a failure
 * leaves the old one current). Never talks to the server. Refuses while a scan of the profile is active; if a scan
 * starts in the meantime the store's single-writer rule makes one of the two fail cleanly (the purge reports "busy").
 */
public final class ExclusionPurger {
	private static final int BATCH = 2000;
	private static final int MAX_LISTED_NAMES = 20;

	private ExclusionPurger() {
	}

	/** Outcome of one purge. */
	public static final class Result {
		public enum Kind {
			/** A new generation without the excluded packages was committed. */
			PURGED,
			/** Nothing in the index matched (or there is no index); nothing was written. */
			NOTHING_TO_PURGE,
			/** A scan (or another writer) is active for the profile; nothing was changed. */
			BUSY
		}

		private final Kind kind;
		private final List<String> packages;
		private final int artifacts;

		Result(Kind kind, List<String> packages, int artifacts) {
			this.kind = kind;
			this.packages = List.copyOf(packages);
			this.artifacts = artifacts;
		}

		public Kind kind() {
			return kind;
		}

		/** Names of the removed packages. */
		public List<String> packages() {
			return packages;
		}

		/** Number of removed artifact records. */
		public int artifacts() {
			return artifacts;
		}
	}

	/**
	 * BLOCKING (index I/O): call from a background thread.
	 *
	 * @param scanActive true while a scan of this profile runs; the purge is then refused
	 */
	public static Result purge(IndexStore store, PackageExclusions exclusions, BooleanSupplier scanActive)
			throws IOException {
		if (scanActive.getAsBoolean()) {
			return new Result(Result.Kind.BUSY, List.of(), 0);
		}
		if (!exclusions.hasRules()) {
			return new Result(Result.Kind.NOTHING_TO_PURGE, List.of(), 0);
		}
		Optional<IndexSnapshot> opened = store.openCurrent();
		if (opened.isEmpty()) {
			return new Result(Result.Kind.NOTHING_TO_PURGE, List.of(), 0);
		}
		try (IndexSnapshot snap = opened.get()) {
			Set<String> doomed = new TreeSet<>();
			for (PackageInfo p : snap.artifacts().packages()) {
				if (exclusions.isExcluded(p.name())) {
					doomed.add(p.name());
				}
			}
			int removed = 0;
			for (ArtifactRecord r : snap.artifacts()) {
				String pkg = r.id().packageName();
				if (exclusions.isExcluded(pkg)) {
					doomed.add(pkg);
					removed++;
				}
			}
			if (doomed.isEmpty()) {
				return new Result(Result.Kind.NOTHING_TO_PURGE, List.of(), 0);
			}
			IndexGeneration gen;
			try {
				gen = store.beginGeneration();
			} catch (IllegalStateException e) {
				return new Result(Result.Kind.BUSY, List.of(), 0);
			}
			try (IndexGeneration g = gen) {
				for (PackageInfo p : snap.artifacts().packages()) {
					if (!doomed.contains(p.name())) {
						g.addPackage(p);
					}
				}
				List<ArtifactRecord> batch = new ArrayList<>(BATCH);
				for (ArtifactRecord r : snap.artifacts()) {
					if (doomed.contains(r.id().packageName())) {
						continue;
					}
					batch.add(r);
					if (batch.size() >= BATCH) {
						g.addArtifacts(batch);
						batch.clear();
					}
				}
				if (!batch.isEmpty()) {
					g.addArtifacts(batch);
				}
				g.commit(purgedReport(store.profileId(), snap.report().orElse(null), doomed, removed));
			}
			return new Result(Result.Kind.PURGED, new ArrayList<>(doomed), removed);
		}
	}

	/**
	 * The previous report minus the purged packages (they must not stay in the package results or the skipped list, or
	 * the store would carry them over again), with the purged names in {@code excludedPackages}.
	 */
	static ScanReport purgedReport(String profileId, ScanReport prev, Set<String> doomed, int removedArtifacts) {
		Instant now = Instant.now();
		List<String> errors = new ArrayList<>();
		List<PackageScanResult> results = new ArrayList<>();
		List<String> skipped = new ArrayList<>();
		Set<String> excluded = new TreeSet<>();
		ScanStatus status = ScanStatus.SUCCESS;
		Instant started = now;
		Instant ended = now;
		String fingerprint = "";
		if (prev != null) {
			for (PackageScanResult r : prev.packageResults()) {
				if (!doomed.contains(r.packageName())) {
					results.add(r);
				}
			}
			for (String s : prev.skippedPackages()) {
				if (!doomed.contains(s)) {
					skipped.add(s);
				}
			}
			excluded.addAll(prev.excludedPackages());
			errors.addAll(prev.errors());
			status = prev.status().isCommittable() ? prev.status() : ScanStatus.PARTIAL;
			started = prev.startedAt();
			ended = prev.endedAt();
			fingerprint = prev.serverFingerprint();
		}
		excluded.addAll(doomed);
		List<String> shown = new ArrayList<>(doomed);
		String names = shown.size() <= MAX_LISTED_NAMES ? String.join(", ", shown)
				: String.join(", ", shown.subList(0, MAX_LISTED_NAMES)) + ", ... (" + (shown.size() - MAX_LISTED_NAMES) + " more)";
		errors.add("Purged " + removedArtifacts + " artifact(s) of " + doomed.size()
				+ " excluded package(s) from the cache without a scan: " + names);
		return new ScanReport(profileId, status, started, ended, results, skipped, errors, fingerprint,
				new ArrayList<>(excluded));
	}
}
