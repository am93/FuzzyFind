package org.brlog.fuzzyfind.index;

import java.io.IOException;
import java.util.Optional;

/**
 * Persistent, per-profile, generation based index. The index is a CACHE of server metadata: it contains no
 * credentials, can be deleted at any time and is rebuilt by scanning.
 *
 * <p>Concurrency model: any number of readers hold {@link IndexSnapshot}s; at most one {@link IndexGeneration} writer
 * per store at a time (a second {@link #beginGeneration()} while one is open throws {@link IllegalStateException}).
 * Commit swaps the current pointer atomically, so readers see either the old or the new generation, never a mix.
 * Old generations are removed after the swap when no reader needs them (implementation detail).
 */
public interface IndexStore {
	/** Version of the on-disk format written by this build. Bump together with an {@link IndexMigrator}. */
	int CURRENT_VERSION = 1;

	String profileId();

	/** @return the current committed generation, or empty if none exists (or it is unreadable / unmigratable) */
	Optional<IndexSnapshot> openCurrent() throws IOException;

	/** Starts writing a new generation. */
	IndexGeneration beginGeneration() throws IOException;

	/** Deletes all generations of this profile (e.g. when the profile is removed). */
	void deleteAll() throws IOException;
}
