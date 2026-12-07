package org.brlog.fuzzyfind.ui.model;

import java.util.Objects;

/**
 * Trailing-edge debouncer: each {@link #trigger()} (re)schedules the action; only the last one within the delay runs.
 * The scheduler is injected (SWT Display timer in the view, a fake in tests). Not thread-safe: call from one thread.
 */
public final class Debouncer {
	/** Schedules a task after a delay. */
	public interface Scheduler {
		/** @return a handle that cancels the task if it did not run yet */
		Runnable schedule(Runnable task, long delayMillis);
	}

	private final Scheduler scheduler;
	private final Runnable action;
	private long delayMillis;
	private Runnable pendingCancel;
	private long token;

	public Debouncer(Scheduler scheduler, long delayMillis, Runnable action) {
		this.scheduler = Objects.requireNonNull(scheduler);
		this.action = Objects.requireNonNull(action);
		this.delayMillis = Math.max(0, delayMillis);
	}

	public void setDelayMillis(long ms) {
		this.delayMillis = Math.max(0, ms);
	}

	public void trigger() {
		cancel();
		final long mine = ++token;
		pendingCancel = scheduler.schedule(() -> {
			if (mine == token) {
				pendingCancel = null;
				action.run();
			}
		}, delayMillis);
	}

	/** Runs the action now, dropping any pending run (e.g. on Enter). */
	public void flush() {
		cancel();
		action.run();
	}

	public void cancel() {
		token++;
		if (pendingCancel != null) {
			pendingCancel.run();
			pendingCancel = null;
		}
	}
}
