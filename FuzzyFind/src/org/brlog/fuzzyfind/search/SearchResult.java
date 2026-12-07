package org.brlog.fuzzyfind.search;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Immutable outcome of a search: best-first items (at most the query limit) and counters. */
public final class SearchResult {
	private final List<ScoredArtifact> items;
	private final int totalMatches;
	private final boolean cancelled;
	private final long elapsedNanos;

	/**
	 * @param items        best first
	 * @param totalMatches matches found before applying the limit (may be a lower bound if cancelled)
	 */
	public SearchResult(List<ScoredArtifact> items, int totalMatches, boolean cancelled, long elapsedNanos) {
		this.items = items == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(items));
		this.totalMatches = Math.max(totalMatches, this.items.size());
		this.cancelled = cancelled;
		this.elapsedNanos = Math.max(0, elapsedNanos);
	}

	public static SearchResult empty() {
		return new SearchResult(List.of(), 0, false, 0);
	}

	public List<ScoredArtifact> items() {
		return items;
	}

	public int totalMatches() {
		return totalMatches;
	}

	/** True if more matches existed than are returned in {@link #items()}. */
	public boolean isTruncated() {
		return totalMatches > items.size();
	}

	/** True if the search was cancelled; items are then partial. */
	public boolean isCancelled() {
		return cancelled;
	}

	public long elapsedNanos() {
		return elapsedNanos;
	}
}
