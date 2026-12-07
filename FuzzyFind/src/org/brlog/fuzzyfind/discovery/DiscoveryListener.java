package org.brlog.fuzzyfind.discovery;

import org.brlog.fuzzyfind.model.PackageInfo;

/** Receives discovery results package by package so the caller can stream them to storage. Must not throw. */
public interface DiscoveryListener {
	/** Number of packages that will be scanned (excluded/disabled ones not counted). */
	default void packagesListed(int toScan, int skipped) {
	}

	/** Excluded or disabled package, not scanned. */
	void packageSkipped(PackageInfo info, String reason);

	default void packageStarted(PackageInfo info, int done, int total) {
	}

	/** Called once per scanned package, including FAILED ones (and the CANCELLED one). */
	void packageFinished(PackageOutcome outcome);
}
