package org.brlog.fuzzyfind.scan;

import java.util.concurrent.CompletableFuture;

import org.brlog.fuzzyfind.model.ScanReport;

/** Handle to a running scan. */
public interface ScanHandle {
	String profileId();

	/** Requests cooperative cancellation; the previous index stays current. Idempotent. */
	void cancel();

	boolean isDone();

	/** Completes normally with the report for every outcome including FAILED and CANCELLED; never exceptionally. */
	CompletableFuture<ScanReport> result();
}
