package org.brlog.fuzzyfind.scan;

/** Immutable progress snapshot delivered to {@link ScanListener#scanProgress}. */
public final class ScanProgress {
	private final String profileId;
	private final String currentPackage;
	private final int packagesDone;
	private final int packagesTotal;
	private final int artifactsFound;
	private final int typesDone;
	private final int typesTotal;

	public ScanProgress(String profileId, String currentPackage, int packagesDone, int packagesTotal,
			int artifactsFound) {
		this(profileId, currentPackage, packagesDone, packagesTotal, artifactsFound, 0, 0);
	}

	/** @param typesDone lookups done of {@code typesTotal} while untyped items of the current package are resolved */
	public ScanProgress(String profileId, String currentPackage, int packagesDone, int packagesTotal,
			int artifactsFound, int typesDone, int typesTotal) {
		this.typesDone = typesDone;
		this.typesTotal = typesTotal;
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

	/** Type lookups done in the current package; meaningful when {@link #typesTotal()} > 0. */
	public int typesDone() {
		return typesDone;
	}

	/** Untyped items of the current package being resolved; 0 when not resolving. */
	public int typesTotal() {
		return typesTotal;
	}

	public int artifactsFound() {
		return artifactsFound;
	}
}
