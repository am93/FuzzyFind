package org.brlog.fuzzyfind.ui.open;

import org.brlog.fuzzyfind.model.ArtifactRecord;

/** Default opener: Opening in Designer has no public API, so it does nothing and says how to fix that. */
public final class NoopOpener implements ArtifactOpener {
	public static final String MESSAGE = "Opening in Designer is not available: no Designer integration is configured. "
			+ "Run the view menu action \"" + OpenFeedback.REPORT_ACTION_NAME + "\" and send the report to the plug-in "
			+ "author, or configure an open command in " + OpenFeedback.CONFIG_PAGE_NAME + ".";

	@Override
	public boolean canOpen(ArtifactRecord record) {
		return false;
	}

	@Override
	public OpenResult open(ArtifactRecord record) {
		return OpenResult.unsupported(MESSAGE);
	}
}
