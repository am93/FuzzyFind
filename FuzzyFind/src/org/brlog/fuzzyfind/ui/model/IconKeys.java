package org.brlog.fuzzyfind.ui.model;

import org.brlog.fuzzyfind.model.ArtifactType;

/** Maps {@link ArtifactType#iconKey()} values to the icon groups shipped in {@code icons/} (SWT-free, testable). */
public final class IconKeys {
	public static final String PACKAGE = "package"; //$NON-NLS-1$
	public static final String SERVER_OK = "server-ok"; //$NON-NLS-1$
	public static final String SERVER_OFF = "server-off"; //$NON-NLS-1$
	public static final String SERVER_ERROR = "server-error"; //$NON-NLS-1$

	private IconKeys() {
	}

	/** Icon group file name (without extension) for a type: service, webservice, rest, document, schema, adapter, trigger, schedule, folder, unknown. */
	public static String groupFor(ArtifactType type) {
		String k = type.iconKey();
		if (k.startsWith("webservice")) { //$NON-NLS-1$
			return "webservice"; //$NON-NLS-1$
		}
		if (k.startsWith("rest")) { //$NON-NLS-1$
			return "rest"; //$NON-NLS-1$
		}
		if (k.startsWith("service")) { //$NON-NLS-1$
			return "service"; //$NON-NLS-1$
		}
		if (k.startsWith("document") || k.startsWith("specification")) { //$NON-NLS-1$ //$NON-NLS-2$
			return "document"; //$NON-NLS-1$
		}
		if (k.startsWith("schema")) { //$NON-NLS-1$
			return "schema"; //$NON-NLS-1$
		}
		if (k.startsWith("adapter")) { //$NON-NLS-1$
			return "adapter"; //$NON-NLS-1$
		}
		if (k.equals("trigger")) { //$NON-NLS-1$
			return "trigger"; //$NON-NLS-1$
		}
		if (k.equals("schedule")) { //$NON-NLS-1$
			return "schedule"; //$NON-NLS-1$
		}
		if (k.equals("folder")) { //$NON-NLS-1$
			return "folder"; //$NON-NLS-1$
		}
		return "unknown"; //$NON-NLS-1$
	}
}
