package org.brlog.fuzzyfind.prefs;

import java.io.IOException;

import org.brlog.fuzzyfind.Activator;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.osgi.service.prefs.BackingStoreException;
import org.osgi.service.prefs.Preferences;

/**
 * {@link ProfileStorage} in the plug-in's instance-scope preferences (one string value). Only non-secret profile data
 * is ever written here; passwords go to secure storage.
 */
public final class PreferenceProfileStorage implements ProfileStorage {
	static final String KEY = "profiles.document"; //$NON-NLS-1$

	private Preferences node() {
		return InstanceScope.INSTANCE.getNode(Activator.PLUGIN_ID);
	}

	@Override
	public String read() {
		return node().get(KEY, null);
	}

	@Override
	public void write(String document) throws IOException {
		Preferences n = node();
		String previous = n.get(KEY, null);
		n.put(KEY, document);
		try {
			n.flush();
		} catch (BackingStoreException e) {
			// keep the in-memory preference node consistent with what is on disk
			if (previous == null) {
				n.remove(KEY);
			} else {
				n.put(KEY, previous);
			}
			throw new IOException("Could not save server profiles", e); //$NON-NLS-1$
		}
	}
}
