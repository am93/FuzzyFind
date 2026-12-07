package org.brlog.fuzzyfind.ui.open;

import org.brlog.fuzzyfind.model.ArtifactRecord;

/**
 * Opens an artifact in some editor/designer. Contributed through the extension point
 * {@code org.brlog.fuzzyfind.artifactOpener}. Implementations must be fast in {@link #canOpen} (called to enable menu
 * items) and must never fake navigation: report failure through {@link OpenResult#unsupported(String)}.
 */
public interface ArtifactOpener {
	boolean canOpen(ArtifactRecord record);

	/** Called on the UI thread. Must not throw for expected failures. */
	OpenResult open(ArtifactRecord record);
}
