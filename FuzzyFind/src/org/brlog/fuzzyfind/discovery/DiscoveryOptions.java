package org.brlog.fuzzyfind.discovery;

/** Guards and switches for {@link ArtifactDiscoverer}. Immutable. */
public final class DiscoveryOptions {
	private final int maxDepth;
	private final int maxArtifactsPerPackage;
	private final int maxNodeFailuresPerPackage;
	private final int maxConsecutiveNetworkFailures;
	private final boolean enrichment;
	private final int maxTotalArtifacts;

	public DiscoveryOptions(int maxDepth, int maxArtifactsPerPackage, int maxNodeFailuresPerPackage,
			int maxConsecutiveNetworkFailures, boolean enrichment) {
		this(maxDepth, maxArtifactsPerPackage, maxNodeFailuresPerPackage, maxConsecutiveNetworkFailures, enrichment,
				DEFAULT_MAX_TOTAL_ARTIFACTS);
	}

	/** Default cap of artifacts read in one scan across all packages. */
	public static final int DEFAULT_MAX_TOTAL_ARTIFACTS = 1_000_000;

	public DiscoveryOptions(int maxDepth, int maxArtifactsPerPackage, int maxNodeFailuresPerPackage,
			int maxConsecutiveNetworkFailures, boolean enrichment, int maxTotalArtifacts) {
		this.maxTotalArtifacts = Math.max(1, maxTotalArtifacts);
		this.maxDepth = Math.max(1, maxDepth);
		this.maxArtifactsPerPackage = Math.max(1, maxArtifactsPerPackage);
		this.maxNodeFailuresPerPackage = Math.max(1, maxNodeFailuresPerPackage);
		this.maxConsecutiveNetworkFailures = Math.max(1, maxConsecutiveNetworkFailures);
		this.enrichment = enrichment;
	}

	/** Depth 64, 500 000 artifacts and 25 skipped folders per package, abort after 3 unreachable packages in a row, 1 000 000 artifacts per scan. */
	public static DiscoveryOptions defaults() {
		return new DiscoveryOptions(64, 500_000, 25, 3, true);
	}

	/**
	 * Artifacts read in one scan over all packages (memory bound). When reached, the package being read ends PARTIAL
	 * and the remaining packages are not scanned (their previous artifacts are kept); the scan is PARTIAL.
	 */
	public int maxTotalArtifacts() {
		return maxTotalArtifacts;
	}

	/** Folder nesting limit below the package root. */
	public int maxDepth() {
		return maxDepth;
	}

	public int maxArtifactsPerPackage() {
		return maxArtifactsPerPackage;
	}

	/** Folders that may fail (skipped) before the whole package counts as failed. */
	public int maxNodeFailuresPerPackage() {
		return maxNodeFailuresPerPackage;
	}

	/** Packages failing with NETWORK in a row before the scan is aborted as FAILED. */
	public int maxConsecutiveNetworkFailures() {
		return maxConsecutiveNetworkFailures;
	}

	/** Whether the optional trigger/scheduler/adapter connection listings are fetched. */
	public boolean enrichment() {
		return enrichment;
	}

	public DiscoveryOptions withMaxTotalArtifacts(int v) {
		return new DiscoveryOptions(maxDepth, maxArtifactsPerPackage, maxNodeFailuresPerPackage,
				maxConsecutiveNetworkFailures, enrichment, v);
	}

	public DiscoveryOptions withEnrichment(boolean v) {
		return new DiscoveryOptions(maxDepth, maxArtifactsPerPackage, maxNodeFailuresPerPackage,
				maxConsecutiveNetworkFailures, v, maxTotalArtifacts);
	}
}
