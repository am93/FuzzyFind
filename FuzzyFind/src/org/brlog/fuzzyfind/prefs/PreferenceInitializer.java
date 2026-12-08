package org.brlog.fuzzyfind.prefs;

import org.brlog.fuzzyfind.Activator;
import org.eclipse.core.runtime.preferences.AbstractPreferenceInitializer;
import org.eclipse.core.runtime.preferences.DefaultScope;
import org.eclipse.core.runtime.preferences.IEclipsePreferences;

/** Default values of the General preferences (registered through org.eclipse.core.runtime.preferences). */
public class PreferenceInitializer extends AbstractPreferenceInitializer {
	@Override
	public void initializeDefaultPreferences() {
		IEclipsePreferences n = DefaultScope.INSTANCE.getNode(Activator.PLUGIN_ID);
		n.putInt(GeneralSettings.RESULT_LIMIT, GeneralSettings.DEFAULT_RESULT_LIMIT);
		n.putInt(GeneralSettings.DEBOUNCE_MS, GeneralSettings.DEFAULT_DEBOUNCE_MS);
		n.put(GeneralSettings.DEFAULT_TYPE_FILTER, ""); //$NON-NLS-1$
		n.putBoolean(GeneralSettings.RESOLVE_TYPES, true);
		n.putInt(GeneralSettings.MAX_TYPE_REQUESTS, GeneralSettings.DEFAULT_MAX_TYPE_REQUESTS);
		n.putBoolean(GeneralSettings.HIGHLIGHT, true);
		n.putInt(GeneralSettings.MAX_PARALLEL, GeneralSettings.DEFAULT_MAX_PARALLEL);
		n.putInt(GeneralSettings.CONNECT_TIMEOUT_SEC, GeneralSettings.DEFAULT_CONNECT_TIMEOUT_SEC);
		n.put(GeneralSettings.EXCLUDED_PACKAGE_PATTERNS, ""); //$NON-NLS-1$
		n.putInt(GeneralSettings.READ_TIMEOUT_SEC, GeneralSettings.DEFAULT_READ_TIMEOUT_SEC);
		n.put(OpenerSettings.COMMAND_ID, ""); //$NON-NLS-1$
		n.put(OpenerSettings.PARAMETER_ID, ""); //$NON-NLS-1$
		n.put(OpenerSettings.VIEW_ID, ""); //$NON-NLS-1$
	}
}
