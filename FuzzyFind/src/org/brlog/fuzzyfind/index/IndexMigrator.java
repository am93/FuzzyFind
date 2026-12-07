package org.brlog.fuzzyfind.index;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Migration hook for the on-disk index format. A store compares a generation's schema version with
 * {@link IndexStore#CURRENT_VERSION} and applies migrators in chain; if no chain exists the generation is treated as
 * absent (the cache is rebuildable by rescanning, so dropping it is always safe).
 */
public interface IndexMigrator {
	int fromVersion();

	int toVersion();

	/** Rewrites the generation directory in place (or throws; the store then discards it). */
	void migrate(Path generationDir) throws IOException;
}
