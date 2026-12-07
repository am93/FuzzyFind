package org.brlog.fuzzyfind.index;

import java.io.IOException;
import java.util.Collection;

import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.PackageInfo;
import org.brlog.fuzzyfind.model.ScanReport;

/**
 * Writer for a NEW generation, invisible to readers until {@link #commit(ScanReport)}. Not thread-safe. Exactly one of
 * commit/abort ends its life; {@link #close()} aborts if neither happened (so try-with-resources is safe).
 */
public interface IndexGeneration extends AutoCloseable {
	/** Number this generation will have once committed. */
	long number();

	void addPackage(PackageInfo info) throws IOException;

	/** Records must belong to the store's profile. */
	void addArtifacts(Collection<ArtifactRecord> records) throws IOException;

	/**
	 * Atomically makes this generation the current one (e.g. write-then-rename of the pointer file) and returns it.
	 * Callers must only commit reports whose status {@link org.brlog.fuzzyfind.model.ScanStatus#isCommittable()};
	 * a failed or cancelled scan is aborted so the previous index stays current.
	 */
	IndexSnapshot commit(ScanReport report) throws IOException;

	/** Discards all written data; the current generation is untouched. Idempotent. */
	void abort();

	@Override
	void close();
}
