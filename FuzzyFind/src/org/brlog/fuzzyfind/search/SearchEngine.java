package org.brlog.fuzzyfind.search;

import java.util.Collection;

import org.brlog.fuzzyfind.connector.CancellationToken;
import org.brlog.fuzzyfind.index.ArtifactIndex;

/**
 * Fuzzy matching over in-memory index views. Pure and SWT-free; never touches the network. Implementations must be
 * thread-safe and callable from a background thread (the UI debounces and cancels superseded searches through the
 * {@link CancellationToken}).
 */
public interface SearchEngine {
	/**
	 * @param indexes candidate indexes (one per profile); skipped when a filter's
	 *                {@link SearchFilter#appliesToProfile(String)} is false
	 * @param cancel  polled periodically; on cancellation a partial, flagged result is returned (never an exception)
	 */
	SearchResult search(SearchQuery query, Collection<? extends ArtifactIndex> indexes, CancellationToken cancel);
}
