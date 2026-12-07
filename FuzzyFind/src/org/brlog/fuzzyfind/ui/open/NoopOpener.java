package org.brlog.fuzzyfind.ui.open;

import org.brlog.fuzzyfind.model.ArtifactRecord;

/** Default opener: Opening in Designer has no public API, so it does nothing and says so. */
public final class NoopOpener implements ArtifactOpener {
	public static final String MESSAGE = "Opening in Designer is not available: copy the name instead.";

	@Override
	public boolean canOpen(ArtifactRecord record) {
		return false;
	}

	@Override
	public OpenResult open(ArtifactRecord record) {
		return OpenResult.unsupported(MESSAGE);
	}
}
