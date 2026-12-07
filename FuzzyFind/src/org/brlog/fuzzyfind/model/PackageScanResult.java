package org.brlog.fuzzyfind.model;

/** Immutable result of scanning one package. */
public final class PackageScanResult {
	private final String packageName;
	private final ScanStatus status;
	private final int artifactCount;
	private final long durationMillis;
	private final String message;

	/**
	 * @param message human readable detail (error or skip reason); must already be credential-scrubbed. May be null.
	 */
	public PackageScanResult(String packageName, ScanStatus status, int artifactCount, long durationMillis,
			String message) {
		if (packageName == null || packageName.isBlank()) {
			throw new IllegalArgumentException("packageName must not be blank");
		}
		this.packageName = packageName;
		this.status = java.util.Objects.requireNonNull(status, "status");
		this.artifactCount = Math.max(0, artifactCount);
		this.durationMillis = Math.max(0, durationMillis);
		this.message = message == null ? "" : message;
	}

	public String packageName() {
		return packageName;
	}

	public ScanStatus status() {
		return status;
	}

	public int artifactCount() {
		return artifactCount;
	}

	public long durationMillis() {
		return durationMillis;
	}

	/** Never null; empty when there is nothing to report. */
	public String message() {
		return message;
	}

	@Override
	public boolean equals(Object o) {
		if (this == o) {
			return true;
		}
		if (!(o instanceof PackageScanResult)) {
			return false;
		}
		PackageScanResult r = (PackageScanResult) o;
		return artifactCount == r.artifactCount && durationMillis == r.durationMillis
				&& packageName.equals(r.packageName) && status == r.status && message.equals(r.message);
	}

	@Override
	public int hashCode() {
		return java.util.Objects.hash(packageName, status, artifactCount, durationMillis, message);
	}

	@Override
	public String toString() {
		return "PackageScanResult[" + packageName + " " + status + " " + artifactCount + "]";
	}
}
