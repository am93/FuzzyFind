package org.brlog.fuzzyfind.prefs;

import org.brlog.fuzzyfind.Activator;
import org.eclipse.core.runtime.preferences.DefaultScope;
import org.eclipse.core.runtime.preferences.IEclipsePreferences;
import org.eclipse.core.runtime.preferences.InstanceScope;

/** Immutable snapshot of the General preferences with clamped values. */
public final class GeneralSettings {
	public static final String RESULT_LIMIT = "resultLimit"; //$NON-NLS-1$
	public static final String DEBOUNCE_MS = "debounceMs"; //$NON-NLS-1$
	public static final String DEFAULT_TYPE_FILTER = "defaultTypeFilter"; //$NON-NLS-1$ artifact type id, empty = all
	public static final String HIGHLIGHT = "highlight"; //$NON-NLS-1$
	/** Look up items the listing leaves untyped with getNode (extra requests). Obsolete key "showDescription" is ignored. */
	public static final String RESOLVE_TYPES = "resolveTypes"; //$NON-NLS-1$
	public static final String MAX_TYPE_REQUESTS = "maxTypeRequests"; //$NON-NLS-1$
	public static final String MAX_PARALLEL = "maxParallelRequests"; //$NON-NLS-1$

	/** Versioned list of global package exclusion regexes, see {@code ExclusionPatternCodec}; empty = none. */
	public static final String EXCLUDED_PACKAGE_PATTERNS = "excludedPackagePatterns"; //$NON-NLS-1$

	public static final String CONNECT_TIMEOUT_SEC = "defaultConnectTimeoutSec"; //$NON-NLS-1$
	public static final String READ_TIMEOUT_SEC = "defaultReadTimeoutSec"; //$NON-NLS-1$

	public static final int DEFAULT_RESULT_LIMIT = 200;
	public static final int DEFAULT_DEBOUNCE_MS = 150;
	public static final int DEFAULT_MAX_PARALLEL = 1;
	public static final int DEFAULT_MAX_TYPE_REQUESTS = 20_000;
	public static final int DEFAULT_CONNECT_TIMEOUT_SEC = 10;
	public static final int DEFAULT_READ_TIMEOUT_SEC = 60;

	private final int resultLimit;
	private final int debounceMs;
	private final String defaultTypeFilter;
	private final boolean resolveTypes;
	private final int maxTypeRequests;
	private final boolean highlight;
	private final int maxParallelRequests;
	private final int connectTimeoutSec;
	private final int readTimeoutSec;

	public GeneralSettings(int resultLimit, int debounceMs, String defaultTypeFilter, boolean highlight,
			int maxParallelRequests, int connectTimeoutSec, int readTimeoutSec, boolean resolveTypes,
			int maxTypeRequests) {
		this.resultLimit = clamp(resultLimit, 1, 10_000);
		this.debounceMs = clamp(debounceMs, 0, 2_000);
		this.defaultTypeFilter = defaultTypeFilter == null ? "" : defaultTypeFilter.trim(); //$NON-NLS-1$
		this.resolveTypes = resolveTypes;
		this.maxTypeRequests = clamp(maxTypeRequests, 0, 1_000_000);
		this.highlight = highlight;
		this.maxParallelRequests = clamp(maxParallelRequests, 1, 8);
		this.connectTimeoutSec = clamp(connectTimeoutSec, 1, 3600);
		this.readTimeoutSec = clamp(readTimeoutSec, 1, 3600);
	}

	public static GeneralSettings defaults() {
		return new GeneralSettings(DEFAULT_RESULT_LIMIT, DEFAULT_DEBOUNCE_MS, "", true, DEFAULT_MAX_PARALLEL, //$NON-NLS-1$
				DEFAULT_CONNECT_TIMEOUT_SEC, DEFAULT_READ_TIMEOUT_SEC, true, DEFAULT_MAX_TYPE_REQUESTS);
	}

	/**
	 * True if a change of this preference key can affect an open search view. Other keys in the node (the profiles
	 * document, the last selected profile, timeouts for NEW profiles, scan parallelism) must not trigger a re-search.
	 *
	 * @param key preference key; null (node cleared or unknown) counts as "may affect"
	 */
	public static boolean affectsView(String key) {
		if (key == null) {
			return true;
		}
		return RESULT_LIMIT.equals(key) || DEBOUNCE_MS.equals(key) || DEFAULT_TYPE_FILTER.equals(key)
				|| HIGHLIGHT.equals(key) || EXCLUDED_PACKAGE_PATTERNS.equals(key);
	}

	static int clamp(int v, int lo, int hi) {
		return Math.max(lo, Math.min(hi, v));
	}

	/** Reads instance preferences (falling back to defaults). Safe to call before the bundle started. */
	public static GeneralSettings load() {
		IEclipsePreferences inst = InstanceScope.INSTANCE.getNode(Activator.PLUGIN_ID);
		IEclipsePreferences def = DefaultScope.INSTANCE.getNode(Activator.PLUGIN_ID);
		return new GeneralSettings(inst.getInt(RESULT_LIMIT, def.getInt(RESULT_LIMIT, DEFAULT_RESULT_LIMIT)),
				inst.getInt(DEBOUNCE_MS, def.getInt(DEBOUNCE_MS, DEFAULT_DEBOUNCE_MS)),
				inst.get(DEFAULT_TYPE_FILTER, def.get(DEFAULT_TYPE_FILTER, "")), //$NON-NLS-1$
				inst.getBoolean(HIGHLIGHT, def.getBoolean(HIGHLIGHT, true)),
				inst.getInt(MAX_PARALLEL, def.getInt(MAX_PARALLEL, DEFAULT_MAX_PARALLEL)),
				inst.getInt(CONNECT_TIMEOUT_SEC, def.getInt(CONNECT_TIMEOUT_SEC, DEFAULT_CONNECT_TIMEOUT_SEC)),
				inst.getInt(READ_TIMEOUT_SEC, def.getInt(READ_TIMEOUT_SEC, DEFAULT_READ_TIMEOUT_SEC)),
				inst.getBoolean(RESOLVE_TYPES, def.getBoolean(RESOLVE_TYPES, true)),
				inst.getInt(MAX_TYPE_REQUESTS, def.getInt(MAX_TYPE_REQUESTS, DEFAULT_MAX_TYPE_REQUESTS)));
	}

	public int resultLimit() {
		return resultLimit;
	}

	public int debounceMs() {
		return debounceMs;
	}

	/** Artifact type id to preselect in the Type filter; empty for "all types". */
	public String defaultTypeFilter() {
		return defaultTypeFilter;
	}

	/** Whether untyped items are looked up with getNode during a scan (default true). */
	public boolean resolveTypes() {
		return resolveTypes;
	}

	/** Most getNode requests per scan for type resolution (default 20000). */
	public int maxTypeRequests() {
		return maxTypeRequests;
	}

	public boolean highlight() {
		return highlight;
	}

	/** Advisory for the scan module (default 1). */
	public int maxParallelRequests() {
		return maxParallelRequests;
	}

	/** Initial connect timeout (seconds) offered for new server profiles. */
	public int connectTimeoutSec() {
		return connectTimeoutSec;
	}

	/** Initial read timeout (seconds) offered for new server profiles. */
	public int readTimeoutSec() {
		return readTimeoutSec;
	}
}
