package org.brlog.fuzzyfind.tests.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.brlog.fuzzyfind.ui.model.Debouncer;
import org.brlog.fuzzyfind.ui.model.QuerySequencer;
import org.junit.jupiter.api.Test;

class DebouncerAndSequencerTest {

	/** Manual scheduler: tasks run only when the test says so. */
	private static final class FakeScheduler implements Debouncer.Scheduler {
		final List<Runnable> tasks = new ArrayList<>();
		int cancelled;

		@Override
		public Runnable schedule(Runnable task, long delayMillis) {
			tasks.add(task);
			return () -> {
				cancelled++;
				tasks.remove(task);
			};
		}

		void runAll() {
			for (Runnable r : new ArrayList<>(tasks)) {
				tasks.remove(r);
				r.run();
			}
		}
	}

	@Test
	void onlyLastTriggerRuns() {
		FakeScheduler s = new FakeScheduler();
		int[] runs = { 0 };
		Debouncer d = new Debouncer(s, 150, () -> runs[0]++);
		d.trigger();
		d.trigger();
		d.trigger();
		assertEquals(1, s.tasks.size());
		s.runAll();
		assertEquals(1, runs[0]);
	}

	@Test
	void flushRunsImmediatelyAndDropsPending() {
		FakeScheduler s = new FakeScheduler();
		int[] runs = { 0 };
		Debouncer d = new Debouncer(s, 150, () -> runs[0]++);
		d.trigger();
		d.flush();
		assertEquals(1, runs[0]);
		s.runAll();
		assertEquals(1, runs[0]);
	}

	@Test
	void cancelPreventsRun() {
		FakeScheduler s = new FakeScheduler();
		int[] runs = { 0 };
		Debouncer d = new Debouncer(s, 150, () -> runs[0]++);
		d.trigger();
		d.cancel();
		s.runAll();
		assertEquals(0, runs[0]);
	}

	@Test
	void staleTaskThatEscapedCancellationDoesNotRun() {
		// A scheduler whose cancel handle does nothing must still not cause a stale run.
		List<Runnable> held = new ArrayList<>();
		int[] runs = { 0 };
		Debouncer d = new Debouncer((t, ms) -> {
			held.add(t);
			return () -> {
			};
		}, 10, () -> runs[0]++);
		d.trigger();
		d.trigger();
		held.forEach(Runnable::run);
		assertEquals(1, runs[0]);
	}

	@Test
	void newerTicketCancelsOlderAndGuardsStaleResults() {
		QuerySequencer q = new QuerySequencer();
		QuerySequencer.Ticket a = q.next();
		assertTrue(a.isCurrent());
		assertFalse(a.isCancelled());
		QuerySequencer.Ticket b = q.next();
		assertFalse(a.isCurrent());
		assertTrue(a.isCancelled());
		assertTrue(b.isCurrent());
	}

	@Test
	void invalidateAllStopsEverything() {
		QuerySequencer q = new QuerySequencer();
		QuerySequencer.Ticket a = q.next();
		q.invalidateAll();
		assertFalse(a.isCurrent());
		assertTrue(a.isCancelled());
		assertTrue(q.next().isCurrent());
	}
}
