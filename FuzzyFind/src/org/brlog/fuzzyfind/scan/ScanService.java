package org.brlog.fuzzyfind.scan;

import java.util.Optional;

import org.brlog.fuzzyfind.model.ScanReport;

/**
 * Orchestrates discovery: connector -> packages (minus excluded/disabled) -> artifacts -> new index generation ->
 * atomic commit. Scans run in background jobs, are strictly READ-ONLY towards the server, and a failed or cancelled
 * scan never replaces the current index.
 *
 * <p>Per-profile lock: at most one scan per profile at a time; different profiles may scan concurrently.
 */
public interface ScanService {
	/**
	 * Starts a scan of the profile (full rescan into a new generation).
	 *
	 * @throws ScanAlreadyRunningException if the profile is already being scanned
	 * @throws IllegalArgumentException    if the profile id is unknown
	 */
	ScanHandle start(String profileId);

	/** The running scan of the profile, if any. */
	Optional<ScanHandle> activeScan(String profileId);

	/** Cancels the running scan of the profile; false if none was running. */
	boolean cancel(String profileId);

	/** Report of the scan that produced the current index generation (survives restarts), if an index exists. */
	Optional<ScanReport> lastSuccessfulScan(String profileId);

	void addListener(ScanListener listener);

	void removeListener(ScanListener listener);
}
