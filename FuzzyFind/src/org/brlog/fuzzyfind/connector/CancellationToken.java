package org.brlog.fuzzyfind.connector;

/** Cooperative cancellation flag passed into long running operations (scans, searches). */
@FunctionalInterface
public interface CancellationToken {
	/** A token that is never cancelled. */
	CancellationToken NONE = () -> false;

	boolean isCancelled();
}
