package org.brlog.fuzzyfind.model;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Immutable summary of one scan of a profile: overall status, per-package results, error messages, skipped packages
 * (disabled on the server; their previous artifacts are carried over) and excluded packages (by the profile's list or a
 * global regex; not scanned, NOT kept in the index). All text is credential-scrubbed by the producer.
 */
public final class ScanReport {
	private final String profileId;
	private final ScanStatus status;
	private final Instant startedAt;
	private final Instant endedAt;
	private final List<PackageScanResult> packageResults;
	private final List<String> skippedPackages;
	private final List<String> excludedPackages;
	private final List<String> errors;
	private final String serverFingerprint;

	public ScanReport(String profileId, ScanStatus status, Instant startedAt, Instant endedAt,
			List<PackageScanResult> packageResults, List<String> skippedPackages, List<String> errors) {
		this(profileId, status, startedAt, endedAt, packageResults, skippedPackages, errors, "");
	}

	/**
	 * @param serverFingerprint identity of the server the scan read (see {@link #fingerprintOf(ServerProfile)}); empty
	 *                          when unknown (reports written before the field existed)
	 */
	public ScanReport(String profileId, ScanStatus status, Instant startedAt, Instant endedAt,
			List<PackageScanResult> packageResults, List<String> skippedPackages, List<String> errors,
			String serverFingerprint) {
		this(profileId, status, startedAt, endedAt, packageResults, skippedPackages, errors, serverFingerprint,
				List.of());
	}

	/**
	 * @param excludedPackages packages dropped by exclusion rules (profile list or global regex); distinct from
	 *                         {@code skippedPackages}, whose previous artifacts are kept
	 */
	public ScanReport(String profileId, ScanStatus status, Instant startedAt, Instant endedAt,
			List<PackageScanResult> packageResults, List<String> skippedPackages, List<String> errors,
			String serverFingerprint, List<String> excludedPackages) {
		this.profileId = Objects.requireNonNull(profileId, "profileId");
		this.status = Objects.requireNonNull(status, "status");
		this.startedAt = Objects.requireNonNull(startedAt, "startedAt");
		this.endedAt = Objects.requireNonNull(endedAt, "endedAt");
		this.packageResults = copy(packageResults);
		this.skippedPackages = copy(skippedPackages);
		this.excludedPackages = copy(excludedPackages);
		this.errors = copy(errors);
		this.serverFingerprint = serverFingerprint == null ? "" : serverFingerprint;
	}

	/** Lowercase {@code scheme://host:port} of the profile; two profiles with the same id but another server differ. */
	public static String fingerprintOf(ServerProfile profile) {
		return profile.baseUrl().toLowerCase(java.util.Locale.ROOT);
	}

	/** Server this report was produced against ({@link #fingerprintOf}); empty if unknown. */
	public String serverFingerprint() {
		return serverFingerprint;
	}

	/** Same report with another error list (all other fields kept). */
	public ScanReport withErrors(List<String> newErrors) {
		return new ScanReport(profileId, status, startedAt, endedAt, packageResults, skippedPackages, newErrors,
				serverFingerprint, excludedPackages);
	}

	private static <T> List<T> copy(List<T> l) {
		return l == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(l));
	}

	public String profileId() {
		return profileId;
	}

	public ScanStatus status() {
		return status;
	}

	public Instant startedAt() {
		return startedAt;
	}

	public Instant endedAt() {
		return endedAt;
	}

	public long durationMillis() {
		return Math.max(0, endedAt.toEpochMilli() - startedAt.toEpochMilli());
	}

	/** Unmodifiable. */
	public List<PackageScanResult> packageResults() {
		return packageResults;
	}

	/** Names of packages not scanned because they are disabled on the server (previous artifacts are kept). Unmodifiable. */
	public List<String> skippedPackages() {
		return skippedPackages;
	}

	/**
	 * Names of packages not scanned and not kept because the profile's exclusion list or a global exclusion regex
	 * matches them. Unmodifiable; empty for reports written before the field existed.
	 */
	public List<String> excludedPackages() {
		return excludedPackages;
	}

	/** Scrubbed error messages. Unmodifiable. */
	public List<String> errors() {
		return errors;
	}

	/** Sum of {@link PackageScanResult#artifactCount()}. */
	public int totalArtifacts() {
		int n = 0;
		for (PackageScanResult r : packageResults) {
			n += r.artifactCount();
		}
		return n;
	}

	/** Number of packages whose own status is not SUCCESS. */
	public int problemPackages() {
		int n = 0;
		for (PackageScanResult r : packageResults) {
			if (r.status() != ScanStatus.SUCCESS) {
				n++;
			}
		}
		return n;
	}

	@Override
	public boolean equals(Object o) {
		if (this == o) {
			return true;
		}
		if (!(o instanceof ScanReport)) {
			return false;
		}
		ScanReport r = (ScanReport) o;
		return profileId.equals(r.profileId) && status == r.status && startedAt.equals(r.startedAt)
				&& endedAt.equals(r.endedAt) && packageResults.equals(r.packageResults)
				&& skippedPackages.equals(r.skippedPackages) && errors.equals(r.errors)
				&& serverFingerprint.equals(r.serverFingerprint) && excludedPackages.equals(r.excludedPackages);
	}

	@Override
	public int hashCode() {
		return Objects.hash(profileId, status, startedAt, endedAt, packageResults, skippedPackages, errors, serverFingerprint,
				excludedPackages);
	}

	@Override
	public String toString() {
		return "ScanReport[" + profileId + " " + status + " artifacts=" + totalArtifacts() + "]";
	}
}
