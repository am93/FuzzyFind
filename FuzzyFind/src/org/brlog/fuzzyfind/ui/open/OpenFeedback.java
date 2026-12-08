package org.brlog.fuzzyfind.ui.open;

/** User-visible texts of the "Open in Designer" flow. SWT-free. */
public final class OpenFeedback {
	/** Label of the view menu action that builds the integration report. */
	public static final String REPORT_ACTION_NAME = "Copy Designer integration report"; //$NON-NLS-1$
	/** Where the opener is configured. */
	public static final String CONFIG_PAGE_NAME = "Preferences > FuzzyFind > Designer integration"; //$NON-NLS-1$

	public static final String COPIED = "Name copied to clipboard — paste it into Designer's Open Integration Server Element dialog."; //$NON-NLS-1$

	private OpenFeedback() {
	}

	/** Message shown inline when an artifact could not be opened and its name was copied to the clipboard. */
	public static String unsupportedWithCopy(OpenResult result, boolean copied) {
		String m = result.message();
		if (!copied) {
			return m;
		}
		return m.isEmpty() ? COPIED : COPIED + " " + m; //$NON-NLS-1$
	}
}
