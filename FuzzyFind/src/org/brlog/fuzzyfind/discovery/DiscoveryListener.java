package org.brlog.fuzzyfind.discovery;

import org.brlog.fuzzyfind.model.PackageInfo;

/** Receives discovery results package by package so the caller can stream them to storage. Must not throw. */
public interface DiscoveryListener {
	/** Number of packages that will be scanned (excluded and disabled ones not counted). */
	default void packagesListed(int toScan, int skipped) {
	}

	/** Disabled package, not scanned; its previous artifacts are carried over. */
	void packageSkipped(PackageInfo info, String reason);

	/**
	 * Package excluded by the profile's list or a global regex: no request is made for it and its previous artifacts
	 * are NOT carried over. Called before {@link #packagesListed}.
	 */
	default void packageExcluded(PackageInfo info, String reason) {
	}

	default void packageStarted(PackageInfo info, int done, int total) {
	}

	/** Called once per scanned package, including FAILED ones (and the CANCELLED one). */
	void packageFinished(PackageOutcome outcome);

	/** Progress of the type resolution of the package being finished: {@code done} of {@code total} lookups. */
	default void typesResolving(PackageInfo info, int done, int total) {
	}

	/**
	 * The record the previous index holds for this id, if any (lets the type resolution reuse earlier results instead
	 * of asking the server again).
	 */
	default java.util.Optional<org.brlog.fuzzyfind.model.ArtifactRecord> previousRecord(String packageName,
			String qualifiedName) {
		return java.util.Optional.empty();
	}
}
