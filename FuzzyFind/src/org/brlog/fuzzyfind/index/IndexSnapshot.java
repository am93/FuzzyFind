package org.brlog.fuzzyfind.index;

import java.time.Instant;
import java.util.Optional;

import org.brlog.fuzzyfind.model.ScanReport;

/**
 * One committed, immutable index generation opened for reading. Readers keep a snapshot while a newer generation is
 * being written or swapped in; closing releases file handles / memory but never deletes the generation.
 */
public interface IndexSnapshot extends AutoCloseable {
	/** Monotonically increasing generation number (1-based). */
	long generation();

	/** Storage schema version this generation was written with (see {@link IndexStore#CURRENT_VERSION}). */
	int schemaVersion();

	Instant createdAt();

	/** Report of the scan that produced this generation, if recorded. */
	Optional<ScanReport> report();

	ArtifactIndex artifacts();

	@Override
	void close();
}
