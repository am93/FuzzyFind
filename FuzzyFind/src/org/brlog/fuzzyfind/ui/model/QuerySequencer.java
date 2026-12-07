package org.brlog.fuzzyfind.ui.model;

import java.util.concurrent.atomic.AtomicLong;

import org.brlog.fuzzyfind.connector.CancellationToken;

/**
 * Stale-result guard: every started query gets a {@link Ticket}; starting a newer one cancels the older token, and a
 * result may only be shown while {@link Ticket#isCurrent()} is still true. Thread-safe.
 */
public final class QuerySequencer {
	private final AtomicLong counter = new AtomicLong();
	private volatile Ticket latest;

	/** One query run. */
	public final class Ticket implements CancellationToken {
		private final long number;
		private volatile boolean cancelled;

		Ticket(long number) {
			this.number = number;
		}

		public long number() {
			return number;
		}

		/** True while no newer ticket was issued and this one was not cancelled. */
		public boolean isCurrent() {
			return !cancelled && counter.get() == number;
		}

		@Override
		public boolean isCancelled() {
			return cancelled || counter.get() != number;
		}

		public void cancel() {
			cancelled = true;
		}
	}

	/** Issues a new ticket and cancels the previous one. */
	public Ticket next() {
		Ticket t = new Ticket(counter.incrementAndGet());
		Ticket old = latest;
		latest = t;
		if (old != null) {
			old.cancel();
		}
		return t;
	}

	/** Invalidates everything in flight (e.g. when the view closes). */
	public void invalidateAll() {
		counter.incrementAndGet();
		Ticket old = latest;
		if (old != null) {
			old.cancel();
		}
	}
}
