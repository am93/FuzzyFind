package org.brlog.fuzzyfind.scan;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.Supplier;

import org.brlog.fuzzyfind.connector.CancellationToken;
import org.brlog.fuzzyfind.connector.CredentialScrubber;
import org.brlog.fuzzyfind.connector.CredentialsProvider;
import org.brlog.fuzzyfind.connector.IsConnectorFactory;
import org.brlog.fuzzyfind.discovery.ArtifactDiscoverer;
import org.brlog.fuzzyfind.discovery.DiscoveryOptions;
import org.brlog.fuzzyfind.exclusion.ExclusionEntry;
import org.brlog.fuzzyfind.index.IndexSnapshot;
import org.brlog.fuzzyfind.index.IndexStore;
import org.brlog.fuzzyfind.model.ProfileRepository;
import org.brlog.fuzzyfind.model.ScanReport;
import org.brlog.fuzzyfind.model.ScanStatus;
import org.brlog.fuzzyfind.model.ServerProfile;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.SubMonitor;
import org.eclipse.core.runtime.jobs.IJobChangeEvent;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.core.runtime.jobs.JobChangeAdapter;

/**
 * {@link ScanService} that runs every scan in a background {@link Job} (not a user job, not a system job) and
 * delegates the work to the Eclipse-free {@link ScanRunner}. One scan per profile; listeners are called from the job
 * thread.
 */
public final class DefaultScanService implements ScanService {
	private final ProfileRepository profiles;
	private final Function<String, IndexStore> stores;
	private final Function<ServerProfile, CredentialsProvider> credentials;
	private final ScanRunner runner;
	private final List<ScanListener> listeners = new CopyOnWriteArrayList<>();
	private final Map<String, Handle> active = new ConcurrentHashMap<>();

	/**
	 * @param stores      index store of a profile id (one store per profile)
	 * @param credentials credentials provider of a profile
	 */
	public DefaultScanService(IsConnectorFactory connectors, Function<String, IndexStore> stores,
			ProfileRepository profiles, Function<ServerProfile, CredentialsProvider> credentials) {
		this(connectors, stores, profiles, credentials, DiscoveryOptions.defaults());
	}

	public DefaultScanService(IsConnectorFactory connectors, Function<String, IndexStore> stores,
			ProfileRepository profiles, Function<ServerProfile, CredentialsProvider> credentials,
			DiscoveryOptions options) {
		this(connectors, stores, profiles, credentials, options, List::of);
	}

	/** @param globalExclusions the global exclusion regexes, read at the start of every scan */
	public DefaultScanService(IsConnectorFactory connectors, Function<String, IndexStore> stores,
			ProfileRepository profiles, Function<ServerProfile, CredentialsProvider> credentials,
			DiscoveryOptions options, Supplier<List<ExclusionEntry>> globalExclusions) {
		this(connectors, stores, profiles, credentials, () -> new ArtifactDiscoverer(options), globalExclusions);
	}

	/**
	 * @param discoverers creates the discoverer of each scan (so preference changes such as the type resolution switch
	 *                    apply to the next scan)
	 */
	public DefaultScanService(IsConnectorFactory connectors, Function<String, IndexStore> stores,
			ProfileRepository profiles, Function<ServerProfile, CredentialsProvider> credentials,
			Supplier<ArtifactDiscoverer> discoverers, Supplier<List<ExclusionEntry>> globalExclusions) {
		this.profiles = profiles;
		this.stores = stores;
		this.credentials = credentials;
		this.runner = new ScanRunner(connectors, discoverers, globalExclusions);
	}

	@Override
	public ScanHandle start(String profileId) {
		ServerProfile profile = profiles.find(profileId)
				.orElseThrow(() -> new IllegalArgumentException("Unknown profile id: " + profileId));
		Handle handle = new Handle(profile);
		if (active.putIfAbsent(profileId, handle) != null) {
			throw new ScanAlreadyRunningException(profileId);
		}
		ScanJob job = new ScanJob(handle);
		handle.job = job;
		job.addJobChangeListener(new JobChangeAdapter() {
			@Override
			public void done(IJobChangeEvent event) {
				// Cancelled before it ever ran: run() was not called, so finish here.
				if (!handle.started.get()) {
					handle.started.set(true);
					notifyStarted(profileId);
					handle.finish(cancelledReport(profile));
				}
			}
		});
		job.schedule();
		return handle;
	}

	@Override
	public Optional<ScanHandle> activeScan(String profileId) {
		return Optional.ofNullable(active.get(profileId));
	}

	@Override
	public boolean cancel(String profileId) {
		Handle h = active.get(profileId);
		if (h == null) {
			return false;
		}
		h.cancel();
		return true;
	}

	@Override
	public Optional<ScanReport> lastSuccessfulScan(String profileId) {
		try {
			IndexStore store = stores.apply(profileId);
			Optional<IndexSnapshot> snap = store.openCurrent();
			if (snap.isEmpty()) {
				return Optional.empty();
			}
			try (IndexSnapshot s = snap.get()) {
				return s.report();
			}
		} catch (java.io.IOException | RuntimeException e) {
			return Optional.empty();
		}
	}

	@Override
	public Optional<String> lastScanTrace(String profileId) {
		return runner.lastTrace(profileId);
	}

	@Override
	public void addListener(ScanListener listener) {
		if (listener != null) {
			listeners.add(listener);
		}
	}

	@Override
	public void removeListener(ScanListener listener) {
		listeners.remove(listener);
	}

	private static ScanReport cancelledReport(ServerProfile profile) {
		Instant now = Instant.now();
		return new ScanReport(profile.id(), ScanStatus.CANCELLED, now, now, Collections.emptyList(),
				Collections.emptyList(), Collections.emptyList());
	}

	private void notifyStarted(String profileId) {
		for (ScanListener l : listeners) {
			try {
				l.scanStarted(profileId);
			} catch (RuntimeException ignore) {
				// listeners must not break scans
			}
		}
	}

	private void notifyProgress(ScanProgress p) {
		for (ScanListener l : listeners) {
			try {
				l.scanProgress(p);
			} catch (RuntimeException ignore) {
				// listeners must not break scans
			}
		}
	}

	private void notifyFinished(ScanReport r) {
		for (ScanListener l : listeners) {
			try {
				l.scanFinished(r);
			} catch (RuntimeException ignore) {
				// listeners must not break scans
			}
		}
	}

	private final class Handle implements ScanHandle {
		final ServerProfile profile;
		final CompletableFuture<ScanReport> result = new CompletableFuture<>();
		final AtomicBoolean started = new AtomicBoolean();
		final AtomicBoolean finished = new AtomicBoolean();
		volatile boolean cancelRequested;
		volatile Job job;

		Handle(ServerProfile profile) {
			this.profile = profile;
		}

		@Override
		public String profileId() {
			return profile.id();
		}

		@Override
		public void cancel() {
			cancelRequested = true;
			Job j = job;
			if (j != null) {
				j.cancel();
			}
		}

		@Override
		public boolean isDone() {
			return result.isDone();
		}

		@Override
		public CompletableFuture<ScanReport> result() {
			return result;
		}

		/** Idempotent: unregisters, notifies listeners, then completes the future. */
		void finish(ScanReport report) {
			if (!finished.compareAndSet(false, true)) {
				return;
			}
			active.remove(profile.id(), this);
			try {
				notifyFinished(report);
			} finally {
				result.complete(report); // even if a listener threw an Error
			}
		}
	}

	private final class ScanJob extends Job {
		private final Handle handle;

		ScanJob(Handle handle) {
			super("FuzzyFind: scanning " + handle.profile.name());
			this.handle = handle;
			setUser(false);
			setSystem(false);
			setPriority(Job.LONG);
		}

		@Override
		protected IStatus run(IProgressMonitor monitor) {
			handle.started.set(true);
			ServerProfile profile = handle.profile;
			ScanReport report = null;
			Throwable fatal = null;
			try {
				SubMonitor sub = SubMonitor.convert(monitor, "Scanning " + profile.name(), 1000);
				CancellationToken token = () -> handle.cancelRequested || monitor.isCanceled();
				notifyStarted(profile.id());
				int[] worked = { 0 };
				report = runner.run(profile, credentials.apply(profile), stores.apply(profile.id()), token, p -> {
					if (!p.currentPackage().isEmpty()) {
						sub.subTask("Package " + p.currentPackage());
					}
					if (p.packagesTotal() > 0) {
						int target = Math.min(1000, p.packagesDone() * 1000 / p.packagesTotal());
						if (target > worked[0]) {
							sub.worked(target - worked[0]);
							worked[0] = target;
						}
					}
					notifyProgress(p);
				});
			} catch (Throwable t) { // NOSONAR: Errors (OutOfMemoryError ...) must not leak the active entry
				fatal = t;
			} finally {
				if (report == null) {
					List<String> errors = new ArrayList<>();
					errors.add(CredentialScrubber.scrub("Unexpected error: "
							+ (fatal == null ? "scan ended without a result" : fatal.getClass().getSimpleName())));
					Instant now = Instant.now();
					report = new ScanReport(profile.id(), ScanStatus.FAILED, now, now, Collections.emptyList(),
							Collections.emptyList(), errors);
				}
				handle.finish(report);
			}
			if (fatal instanceof Error) {
				throw (Error) fatal; // after cleanup: let the VM/job manager see it
			}
			return Status.OK_STATUS;
		}
	}
}
