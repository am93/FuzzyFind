package org.brlog.fuzzyfind.prefs;

import org.brlog.fuzzyfind.Activator;
import org.eclipse.core.runtime.preferences.IEclipsePreferences;
import org.eclipse.core.runtime.preferences.InstanceScope;

/**
 * Immutable snapshot of the user-supplied "Designer integration" settings: the id of an Eclipse command to run, the id
 * of that command's parameter that receives the qualified name ({@code ns.sub:name}), and an optional view id to show
 * first. Nothing here is verified against a real Designer: the user supplies the ids (see
 * docs/DESIGNER-INTEGRATION.md). SWT-free.
 */
public final class OpenerSettings {
	public static final String COMMAND_ID = "designerOpenCommandId"; //$NON-NLS-1$
	public static final String PARAMETER_ID = "designerOpenParameterId"; //$NON-NLS-1$
	public static final String VIEW_ID = "designerRevealViewId"; //$NON-NLS-1$

	private static final int MAX_ID_LENGTH = 256;

	private final String commandId;
	private final String parameterId;
	private final String viewId;

	private OpenerSettings(String commandId, String parameterId, String viewId) {
		this.commandId = commandId;
		this.parameterId = parameterId;
		this.viewId = viewId;
	}

	/** Nothing configured. */
	public static OpenerSettings none() {
		return new OpenerSettings("", "", ""); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
	}

	/**
	 * Trims the raw values (null = empty). Values that are not plausible ids (see {@link #validateId}) are dropped so
	 * that a corrupt preference can never lead to a command being run with nonsense.
	 */
	public static OpenerSettings of(String commandId, String parameterId, String viewId) {
		return new OpenerSettings(clean(commandId), clean(parameterId), clean(viewId));
	}

	private static String clean(String v) {
		String t = v == null ? "" : v.trim(); //$NON-NLS-1$
		return validateId(t) == null ? t : ""; //$NON-NLS-1$
	}

	/** @return null if {@code id} is empty or a plausible Eclipse id; otherwise the reason it is rejected */
	public static String validateId(String id) {
		if (id == null || id.isEmpty()) {
			return null;
		}
		if (id.length() > MAX_ID_LENGTH) {
			return "too long (max " + MAX_ID_LENGTH + " characters)"; //$NON-NLS-1$ //$NON-NLS-2$
		}
		for (int i = 0; i < id.length(); i++) {
			char c = id.charAt(i);
			if (Character.isWhitespace(c) || Character.isISOControl(c)) {
				return "must not contain spaces or control characters"; //$NON-NLS-1$
			}
		}
		return null;
	}

	/** Reads the instance preferences. Safe to call before the bundle started (then nothing is configured). */
	public static OpenerSettings load() {
		IEclipsePreferences n = InstanceScope.INSTANCE.getNode(Activator.PLUGIN_ID);
		return of(n.get(COMMAND_ID, ""), n.get(PARAMETER_ID, ""), n.get(VIEW_ID, "")); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
	}

	/** True if a command id is set; only then is the configured opener active. */
	public boolean isConfigured() {
		return !commandId.isEmpty();
	}

	public String commandId() {
		return commandId;
	}

	/** Id of the command parameter that receives the qualified name; empty = run the command without parameters. */
	public String parameterId() {
		return parameterId;
	}

	/** View to show before running the command; empty = none. */
	public String viewId() {
		return viewId;
	}
}
