package org.brlog.fuzzyfind;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Stream;

import org.brlog.fuzzyfind.connector.HttpInvokeConnectorFactory;
import org.brlog.fuzzyfind.connector.IsConnectorFactory;
import org.brlog.fuzzyfind.index.CacheLocator;
import org.brlog.fuzzyfind.index.FileIndexStore;
import org.brlog.fuzzyfind.index.IndexStore;
import org.brlog.fuzzyfind.model.ServerProfile;
import org.brlog.fuzzyfind.exclusion.ExclusionEntry;
import org.brlog.fuzzyfind.exclusion.ExclusionPurger;
import org.brlog.fuzzyfind.exclusion.PackageExclusions;
import org.brlog.fuzzyfind.discovery.DiscoveryOptions;
import org.brlog.fuzzyfind.prefs.ExclusionSettings;
import org.brlog.fuzzyfind.prefs.GeneralSettings;
import org.brlog.fuzzyfind.prefs.PreferenceProfileStorage;
import org.brlog.fuzzyfind.prefs.ProfilesStore;
import org.brlog.fuzzyfind.scan.DefaultScanService;
import org.brlog.fuzzyfind.scan.ScanService;
import org.brlog.fuzzyfind.search.FuzzySearchEngine;
import org.brlog.fuzzyfind.search.SearchEngine;
import org.brlog.fuzzyfind.security.EquinoxSecretBackend;
import org.brlog.fuzzyfind.security.SecretStoreException;
import org.brlog.fuzzyfind.security.SecureStoreCredentialsProvider;
import org.brlog.fuzzyfind.ui.open.ExtensionOpeners;
import org.brlog.fuzzyfind.ui.open.OpenerRegistry;

/**
 * The ONE place where concrete implementations are constructed (lazy singleton). UI code only sees the interfaces.
 *
 * <p>The accessors return {@link Optional} so that the UI degrades to a "not available in this build" message if a
 * module is ever left unwired (see {@link #wire()}).
 */
public final class FuzzyFindServices {
	private static FuzzyFindServices instance;

	private final ProfilesStore profiles = new ProfilesStore(new PreferenceProfileStorage());
	private final SecureStoreCredentialsProvider credentials = new SecureStoreCredentialsProvider(
			new EquinoxSecretBackend());
	private OpenerRegistry openers;

	private IsConnectorFactory connectorFactory;
	private SearchEngine searchEngine;
	private ScanService scanService;
	private final Map<String, IndexStore> indexStores = new HashMap<>();
	private final List<CacheListener> cacheListeners = new CopyOnWriteArrayList<>();

	private static final long SCAN_STOP_TIMEOUT_SECONDS = 30;

	/** Notified (on the thread that clears the cache, NOT necessarily the UI thread) around cache deletion. */
	public interface CacheListener {
		/** About to delete; holders of open snapshots must release them. {@code profileId} null = all profiles. */
		default void cacheClearing(String profileId) {
		}

		/** Deletion finished (also after a partial failure). {@code profileId} null = all profiles. */
		void cacheCleared(String profileId);

		/** The current index of the profile was replaced by a new generation outside a scan (cache purge). */
		default void cacheChanged(String profileId) {
		}
	}

	private FuzzyFindServices() {
		wire();
	}

	/** The shared instance (created on first use). */
	public static synchronized FuzzyFindServices get() {
		if (instance == null) {
			instance = new FuzzyFindServices();
		}
		return instance;
	}

	/** Bundle stop: cancels running scans (briefly waits), drops the singleton. Never throws. */
	static void shutdown() {
		FuzzyFindServices s;
		synchronized (FuzzyFindServices.class) {
			s = instance;
			instance = null;
		}
		if (s != null) {
			s.stop();
		}
	}

	private void stop() {
		try {
			Set<String> ids = new LinkedHashSet<>();
			synchronized (this) {
				ids.addAll(indexStores.keySet());
			}
			try {
				for (ServerProfile p : profiles.list()) {
					ids.add(p.id());
				}
			} catch (RuntimeException e) {
				// preferences may already be unavailable during shutdown
			}
			ScanService ss = scanService;
			if (ss != null) {
				for (String id : ids) {
					try {
						ss.cancel(id);
					} catch (RuntimeException e) {
						// keep going
					}
				}
				awaitScans(ss, ids, 3);
			}
			cacheListeners.clear();
			synchronized (this) {
				indexStores.clear();
			}
			// Connectors are created per use (scan / test) and closed by their user; the factory holds no executor.
		} catch (RuntimeException | LinkageError e) {
			Activator.logWarning("Error while stopping FuzzyFind services", e); //$NON-NLS-1$
		}
	}

	// =====================================================================================================
	// WIRING SECTION: the only place that names implementation classes of other modules.
	// =====================================================================================================
	private void wire() {
		connectorFactory = new HttpInvokeConnectorFactory();
		searchEngine = new FuzzySearchEngine();
		scanService = new DefaultScanService(connectorFactory, this::storeFor, profiles, profile -> credentials,
				() -> {
					GeneralSettings gs = GeneralSettings.load();
					return new org.brlog.fuzzyfind.discovery.ArtifactDiscoverer(DiscoveryOptions.defaults()
							.withTypeResolution(gs.resolveTypes(), gs.maxTypeRequests()));
				}, ExclusionSettings::load);
	}

	private IndexStore createIndexStore(String profileId) {
		return new FileIndexStore(cacheLocator().root(), profileId);
	}
	// ===================================== end of wiring section =========================================

	public ProfilesStore profiles() {
		return profiles;
	}

	public SecureStoreCredentialsProvider credentials() {
		return credentials;
	}

	public synchronized OpenerRegistry openers() {
		if (openers == null) {
			openers = ExtensionOpeners.load();
		}
		return openers;
	}

	public Optional<IsConnectorFactory> connectorFactory() {
		return Optional.ofNullable(connectorFactory);
	}

	public Optional<SearchEngine> searchEngine() {
		return Optional.ofNullable(searchEngine);
	}

	public Optional<ScanService> scanService() {
		return Optional.ofNullable(scanService);
	}

	/** Cached per-profile index store (the same instance the scan service writes through). */
	public Optional<IndexStore> indexStore(String profileId) {
		return Optional.ofNullable(storeFor(profileId));
	}

	private synchronized IndexStore storeFor(String profileId) {
		IndexStore s = indexStores.get(profileId);
		if (s == null) {
			s = createIndexStore(profileId);
			indexStores.put(profileId, s);
		}
		return s;
	}

	public CacheLocator cacheLocator() {
		return Activator.cacheLocator();
	}

	public void addCacheListener(CacheListener l) {
		if (l != null) {
			cacheListeners.add(l);
		}
	}

	public void removeCacheListener(CacheListener l) {
		cacheListeners.remove(l);
	}

	/** Cancels scans of the given profiles and waits (bounded) until they have finished. */
	private static boolean awaitScans(ScanService ss, Set<String> ids, long timeoutSeconds) {
		boolean allStopped = true;
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds);
		for (String id : ids) {
			Optional<org.brlog.fuzzyfind.scan.ScanHandle> h = ss.activeScan(id);
			if (h.isEmpty()) {
				continue;
			}
			h.get().cancel();
			long left = Math.max(1, deadline - System.nanoTime());
			try {
				h.get().result().get(left, TimeUnit.NANOSECONDS);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				return false;
			} catch (ExecutionException | TimeoutException e) {
				allStopped = false;
			}
		}
		return allStopped;
	}

	/**
	 * Deletes the cached index of one profile (or of all when {@code profileId} is null). The cache holds no secrets
	 * and is rebuilt by scanning. BLOCKING: cancels running scans of the affected profiles and waits for them, then
	 * deletes through the shared {@link IndexStore} instances (so the store lock is honoured). Must be called from a
	 * background thread, never the UI thread. Registered {@link CacheListener}s are notified before and after.
	 */
	public void clearCache(String profileId) throws IOException {
		CacheLocator loc = cacheLocator();
		Set<String> ids = new LinkedHashSet<>();
		List<Path> strays = new java.util.ArrayList<>();
		if (profileId != null) {
			ids.add(profileId);
		} else {
			synchronized (this) {
				ids.addAll(indexStores.keySet());
			}
			Path root = loc.root();
			if (Files.isDirectory(root)) {
				try (Stream<Path> children = Files.list(root)) {
					for (Path c : (Iterable<Path>) children::iterator) {
						if (!Files.isDirectory(c)) {
							continue;
						}
						String n = c.getFileName().toString();
						try {
							loc.profileDir(n);
							ids.add(n);
						} catch (IllegalArgumentException e) {
							strays.add(c); // not a profile directory name: plain garbage
						}
					}
				}
			}
		}
		for (CacheListener l : cacheListeners) {
			try {
				l.cacheClearing(profileId);
			} catch (RuntimeException e) {
				// a faulty listener must not block the deletion
			}
		}
		IOException failure = null;
		try {
			ScanService ss = scanService;
			if (ss != null && !awaitScans(ss, ids, SCAN_STOP_TIMEOUT_SECONDS)) {
				failure = new IOException("A running scan did not stop in time; the cache was not cleared."); //$NON-NLS-1$
			} else {
				for (String id : ids) {
					try {
						IndexStore st = storeFor(id);
						st.deleteAll();
					} catch (IOException e) {
						if (failure == null) {
							failure = e;
						}
					}
				}
				for (Path c : strays) {
					try {
						deleteTree(c);
					} catch (IOException e) {
						if (failure == null) {
							failure = e;
						}
					}
				}
			}
		} finally {
			for (CacheListener l : cacheListeners) {
				try {
					l.cacheCleared(profileId);
				} catch (RuntimeException e) {
					// ignore
				}
			}
		}
		if (failure != null) {
			throw failure;
		}
	}

	/**
	 * Removes the artifacts of excluded packages (profile list plus the given global regexes) from the cached index of
	 * every profile, without a scan and without contacting any server. Profiles with a running scan are left alone and
	 * reported. BLOCKING (index I/O): call from a background thread, never the UI thread. Open views are notified.
	 *
	 * @return one human readable line per profile
	 */
	public List<String> purgeExcludedPackages(List<ExclusionEntry> globalEntries) {
		List<String> lines = new java.util.ArrayList<>();
		ScanService ss = scanService;
		for (ServerProfile p : profiles.list()) {
			String label = p.name();
			try {
				PackageExclusions ex = PackageExclusions.forProfile(globalEntries, p);
				ExclusionPurger.Result r = ExclusionPurger.purge(storeFor(p.id()), ex,
						() -> ss != null && ss.activeScan(p.id()).isPresent());
				switch (r.kind()) {
				case BUSY:
					lines.add(label + ": not purged, a scan is running. Cancel it or wait until it has finished, then purge again."); //$NON-NLS-1$
					break;
				case NOTHING_TO_PURGE:
					lines.add(label + ": nothing to purge."); //$NON-NLS-1$
					break;
				default:
					lines.add(label + ": removed " + r.artifacts() + " artifacts of " + r.packages().size() //$NON-NLS-1$ //$NON-NLS-2$
							+ " package(s)."); //$NON-NLS-1$
					for (CacheListener l : cacheListeners) {
						try {
							l.cacheChanged(p.id());
						} catch (RuntimeException e) {
							// a faulty listener must not break the purge
						}
					}
				}
				for (String w : ex.warnings()) {
					lines.add(label + ": warning: " + w); //$NON-NLS-1$
				}
			} catch (IOException | RuntimeException e) {
				Activator.logWarning("Could not purge excluded packages of " + label, e); //$NON-NLS-1$
				lines.add(label + ": could not purge (" + e.getClass().getSimpleName() + "); the previous index is unchanged."); //$NON-NLS-1$ //$NON-NLS-2$
			}
		}
		if (lines.isEmpty()) {
			lines.add("No servers configured."); //$NON-NLS-1$
		}
		return lines;
	}

	/**
	 * Removes a server completely, in an order that cannot leave an orphan behind: running scan is cancelled and
	 * awaited, then the stored password and the cache are deleted, and only then the profile itself. The first failure
	 * aborts the sequence with the profile still listed, so the user can simply retry the removal (every step is
	 * idempotent). BLOCKING: call from a background thread.
	 */
	public void removeProfile(String profileId) throws IOException, SecretStoreException {
		ScanService ss = scanService;
		if (ss != null && !awaitScans(ss, Set.of(profileId), SCAN_STOP_TIMEOUT_SECONDS)) {
			throw new IOException("A running scan of this server did not stop in time."); //$NON-NLS-1$
		}
		credentials.clear(profileId);
		try {
			clearCache(profileId);
		} finally {
			synchronized (this) {
				indexStores.remove(profileId);
			}
		}
		profiles.delete(profileId); // IllegalStateException if the preferences cannot be written; profile stays
	}

	private static void deleteTree(Path dir) throws IOException {
		if (!Files.exists(dir)) {
			return;
		}
		try (Stream<Path> walk = Files.walk(dir)) {
			for (Path p : (Iterable<Path>) walk.sorted(Comparator.reverseOrder())::iterator) {
				Files.deleteIfExists(p);
			}
		}
	}
}
