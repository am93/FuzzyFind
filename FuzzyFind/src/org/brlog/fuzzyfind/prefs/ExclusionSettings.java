package org.brlog.fuzzyfind.prefs;

import java.util.ArrayList;
import java.util.List;

import org.brlog.fuzzyfind.Activator;
import org.brlog.fuzzyfind.exclusion.ExclusionEntry;
import org.brlog.fuzzyfind.exclusion.ExclusionPatternCodec;
import org.eclipse.core.runtime.preferences.DefaultScope;
import org.eclipse.core.runtime.preferences.IEclipsePreferences;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.osgi.service.prefs.BackingStoreException;

/** Global package exclusion regexes in the instance preferences (one versioned string value). */
public final class ExclusionSettings {
	private ExclusionSettings() {
	}

	/** Entries in stored order; damaged parts are skipped (see {@link #loadWarnings()}). Never throws. */
	public static List<ExclusionEntry> load() {
		try {
			return decode().entries();
		} catch (RuntimeException e) {
			return new ArrayList<>();
		}
	}

	/** Problems found while decoding the stored value (unknown format, damaged entries). */
	public static List<String> loadWarnings() {
		try {
			return decode().warnings();
		} catch (RuntimeException e) {
			return List.of("The exclusion list could not be read from the preferences."); //$NON-NLS-1$
		}
	}

	private static ExclusionPatternCodec.Decoded decode() {
		IEclipsePreferences inst = InstanceScope.INSTANCE.getNode(Activator.PLUGIN_ID);
		IEclipsePreferences def = DefaultScope.INSTANCE.getNode(Activator.PLUGIN_ID);
		return ExclusionPatternCodec
				.decode(inst.get(GeneralSettings.EXCLUDED_PACKAGE_PATTERNS, def.get(GeneralSettings.EXCLUDED_PACKAGE_PATTERNS, ""))); //$NON-NLS-1$
	}

	/** Stores and flushes the list. */
	public static void save(List<ExclusionEntry> entries) throws BackingStoreException {
		IEclipsePreferences n = InstanceScope.INSTANCE.getNode(Activator.PLUGIN_ID);
		String v = ExclusionPatternCodec.encode(entries);
		if (v.isEmpty()) {
			n.remove(GeneralSettings.EXCLUDED_PACKAGE_PATTERNS);
		} else {
			n.put(GeneralSettings.EXCLUDED_PACKAGE_PATTERNS, v);
		}
		n.flush();
	}
}
