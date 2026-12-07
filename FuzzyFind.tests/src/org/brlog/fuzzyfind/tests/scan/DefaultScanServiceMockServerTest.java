package org.brlog.fuzzyfind.tests.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.brlog.fuzzyfind.connector.HttpInvokeConnectorFactory;
import org.brlog.fuzzyfind.model.ProfileRepository;
import org.brlog.fuzzyfind.model.ScanReport;
import org.brlog.fuzzyfind.model.ScanStatus;
import org.brlog.fuzzyfind.model.ServerProfile;
import org.brlog.fuzzyfind.scan.DefaultScanService;
import org.brlog.fuzzyfind.scan.ScanAlreadyRunningException;
import org.brlog.fuzzyfind.scan.ScanHandle;
import org.brlog.fuzzyfind.scan.ScanListener;
import org.brlog.fuzzyfind.scan.ScanProgress;
import org.brlog.fuzzyfind.tests.support.InMemoryIndexStore;
import org.brlog.fuzzyfind.tests.support.MockIsServer;
import org.brlog.fuzzyfind.tests.support.MockIsServer.Response;
import org.eclipse.core.runtime.jobs.Job;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Exercises the Eclipse Job adapter around ScanRunner against the in-process MOCK server. */
class DefaultScanServiceMockServerTest {
	private MockIsServer server;
	private DefaultScanService service;
	private final Map<String, InMemoryIndexStore> stores = new HashMap<>();
	private final List<ServerProfile> profiles = new ArrayList<>();

	private static final class Events implements ScanListener {
		final List<String> events = Collections.synchronizedList(new ArrayList<>());
		final AtomicReference<Thread> thread = new AtomicReference<>();
		final AtomicReference<Boolean> userJob = new AtomicReference<>();
		final AtomicReference<Boolean> systemJob = new AtomicReference<>();
		volatile ScanReport finished;

		@Override
		public void scanStarted(String profileId) {
			events.add("started");
			thread.set(Thread.currentThread());
			Job j = Job.getJobManager().currentJob();
			if (j != null) {
				userJob.set(j.isUser());
				systemJob.set(j.isSystem());
			}
		}

		@Override
		public void scanProgress(ScanProgress p) {
			events.add("progress");
		}

		@Override
		public void scanFinished(ScanReport r) {
			events.add("finished");
			finished = r;
		}
	}

	@BeforeEach
	void start() throws Exception {
		server = MockIsServer.http();
		profiles.add(server.profileBuilder("s1").excludedPackages(List.of("PkgExcluded")).build());
		ProfileRepository repo = new ProfileRepository() {
			@Override
			public List<ServerProfile> list() {
				return profiles;
			}

			@Override
			public Optional<ServerProfile> find(String id) {
				return profiles.stream().filter(p -> p.id().equals(id)).findFirst();
			}

			@Override
			public void save(ServerProfile p) {
				profiles.add(p);
			}

			@Override
			public void delete(String id) {
				profiles.removeIf(p -> p.id().equals(id));
			}
		};
		service = new DefaultScanService(new HttpInvokeConnectorFactory(),
				id -> stores.computeIfAbsent(id, InMemoryIndexStore::new), repo, p -> (org.brlog.fuzzyfind.connector.CredentialsProvider) pr -> MockIsServer.PASSWORD.toCharArray());
	}

	@AfterEach
	void stop() {
		server.close();
	}

	@Test
	void scanRunsInBackgroundJobAndNotifiesListenersOffTheCallingThread() throws Exception {
		Events ev = new Events();
		service.addListener(ev);
		assertTrue(service.lastSuccessfulScan("s1").isEmpty());
		ScanHandle h = service.start("s1");
		ScanReport r = h.result().get(60, TimeUnit.SECONDS);
		assertEquals(ScanStatus.SUCCESS, r.status(), r.errors().toString());
		assertTrue(h.isDone());
		assertEquals("started", ev.events.get(0));
		assertEquals("finished", ev.events.get(ev.events.size() - 1));
		assertEquals(1, ev.events.stream().filter(e -> e.equals("finished")).count());
		assertEquals(1, ev.events.stream().filter(e -> e.equals("started")).count());
		assertTrue(ev.events.contains("progress"));
		assertTrue(ev.finished == r);
		assertFalse(ev.thread.get() == Thread.currentThread());
		assertEquals(Boolean.FALSE, ev.userJob.get(), "scan job must not be a user job");
		assertEquals(Boolean.FALSE, ev.systemJob.get(), "scan job must not be a system job");
		Optional<ScanReport> last = service.lastSuccessfulScan("s1");
		assertTrue(last.isPresent());
		assertEquals(ScanStatus.SUCCESS, last.get().status());
		assertTrue(service.activeScan("s1").isEmpty());
		service.removeListener(ev);
	}

	@Test
	void secondScanOfTheSameProfileIsRejectedAndCancelKeepsPreviousIndex() throws Exception {
		assertEquals(ScanStatus.SUCCESS, service.start("s1").result().get(60, TimeUnit.SECONDS).status());
		server.override("wm.server.packages:packageList", null, null, Response.delayed("{\"packages\":[]}", 8000));
		ScanHandle h = service.start("s1");
		assertThrows(ScanAlreadyRunningException.class, () -> service.start("s1"));
		assertTrue(service.activeScan("s1").isPresent());
		long t0 = System.nanoTime();
		assertTrue(service.cancel("s1"));
		ScanReport r = h.result().get(20, TimeUnit.SECONDS);
		assertEquals(ScanStatus.CANCELLED, r.status());
		assertTrue((System.nanoTime() - t0) / 1_000_000 < 6000, "cancel must interrupt the in-flight request");
		assertEquals(1, stores.get("s1").commits);
		assertEquals(1, stores.get("s1").currentGeneration());
		assertTrue(service.activeScan("s1").isEmpty());
		assertFalse(service.cancel("s1"));
		// the lock is released: a new scan can start
		server.clearOverrides();
		assertEquals(ScanStatus.SUCCESS, service.start("s1").result().get(60, TimeUnit.SECONDS).status());
		assertEquals(2, stores.get("s1").currentGeneration());
	}

	@Test
	void unknownProfileIsRejected() {
		assertThrows(IllegalArgumentException.class, () -> service.start("nope"));
	}

	@Test
	void failedScanStillCompletesTheFutureNormally() throws Exception {
		server.override("wm.server.packages:packageList", null, null, Response.status(401, "{}"));
		ScanReport r = service.start("s1").result().get(60, TimeUnit.SECONDS);
		assertEquals(ScanStatus.FAILED, r.status());
		assertEquals(0, stores.get("s1").commits);
		assertTrue(service.lastSuccessfulScan("s1").isEmpty());
	}

	@Test
	void anErrorInsideTheJobStillFinishesTheHandleAndFreesTheProfile() throws Exception {
		Events ev = new Events();
		DefaultScanService boom = new DefaultScanService(new HttpInvokeConnectorFactory(),
				id -> stores.computeIfAbsent(id, InMemoryIndexStore::new), new ProfileRepository() {
					@Override
					public List<ServerProfile> list() {
						return profiles;
					}

					@Override
					public Optional<ServerProfile> find(String id) {
						return profiles.stream().filter(p -> p.id().equals(id)).findFirst();
					}

					@Override
					public void save(ServerProfile p) {
					}

					@Override
					public void delete(String id) {
					}
				}, p -> {
					throw new OutOfMemoryError("simulated");
				});
		boom.addListener(ev);
		ScanHandle h = boom.start("s1");
		ScanReport r = h.result().get(30, TimeUnit.SECONDS);
		assertEquals(ScanStatus.FAILED, r.status());
		assertTrue(r.errors().get(0).contains("OutOfMemoryError"), r.errors().toString());
		assertFalse(r.errors().toString().contains("simulated"));
		assertTrue(boom.activeScan("s1").isEmpty(), "the active entry must not leak");
		assertEquals(1, ev.events.stream().filter(e -> e.equals("finished")).count());
		// the profile can be scanned again
		assertTrue(boom.start("s1").result().get(30, TimeUnit.SECONDS).status() == ScanStatus.FAILED);
	}
}
