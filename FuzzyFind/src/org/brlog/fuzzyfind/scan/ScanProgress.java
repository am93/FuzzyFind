package org.brlog.fuzzyfind.scan;

/** Immutable progress snapshot delivered to {@link ScanListener#scanProgress}. */
public final class ScanProgress {
	private final String profileId;
	private final String currentPackage;
	private final int packagesDone;
	private final int packagesTotal;
	private final int artifactsFound;

	public ScanProgress(String profileId, String currentPackage, int packagesDone, int packagesTotal,
			int artifactsFound) {
		this.profileId = profileId;
		this.currentPackage = currentPackage == null ? "" : currentPackage;
		this.packagesDone = packagesDone;
		this.packagesTotal = packagesTotal;
		this.artifactsFound = artifactsFound;
	}

	public String profileId() {
		return profileId;
	}

	/** Package being read now; empty while listing packages. */
	public String currentPackage() {
		return currentPackage;
	}

	public int packagesDone() {
		return packagesDone;
	}

	/** 0 while not yet known. */
	public int packagesTotal() {
		return packagesTotal;
	}

	public int artifactsFound() {
		return artifactsFound;
	}
}
