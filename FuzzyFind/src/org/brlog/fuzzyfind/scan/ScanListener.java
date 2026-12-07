package org.brlog.fuzzyfind.scan;

import org.brlog.fuzzyfind.model.ScanReport;

/**
 * Observer of scans. Called from the scan's background thread, NOT the UI thread: UI code must hop to the display
 * thread itself. Methods must return quickly and not throw.
 */
public interface ScanListener {
	default void scanStarted(String profileId) {
	}

	default void scanProgress(ScanProgress progress) {
	}

	/** Always called exactly once per started scan, also for FAILED and CANCELLED. */
	default void scanFinished(ScanReport report) {
	}
}
