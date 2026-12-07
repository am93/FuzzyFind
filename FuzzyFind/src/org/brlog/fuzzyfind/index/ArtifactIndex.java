package org.brlog.fuzzyfind.index;

import java.util.List;
import java.util.Optional;

import org.brlog.fuzzyfind.model.ArtifactId;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.PackageInfo;

/**
 * Read-only, thread-safe view of all artifacts of ONE profile in ONE generation. Iteration order is the natural order
 * of {@link ArtifactRecord}. The view stays valid until its {@link IndexSnapshot} is closed.
 */
public interface ArtifactIndex extends Iterable<ArtifactRecord> {
	String profileId();

	int size();

	Optional<ArtifactRecord> get(ArtifactId id);

	/** Packages known at scan time (including skipped ones). Unmodifiable. */
	List<PackageInfo> packages();
}
