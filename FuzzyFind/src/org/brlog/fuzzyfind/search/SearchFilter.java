package org.brlog.fuzzyfind.search;

import org.brlog.fuzzyfind.model.ArtifactRecord;

/**
 * One AND-ed restriction of a {@link SearchQuery}. To add a new filter (e.g. "modified after"), implement this
 * interface (or add a factory to {@link SearchFilters}) and add it with {@link SearchQuery.Builder#filter(SearchFilter)};
 * neither the engine nor the query class change.
 */
public interface SearchFilter {
	/** Stable id for UI state, e.g. {@code "types"}. */
	String id();

	boolean accepts(ArtifactRecord record);

	/** Lets the engine skip whole profile indexes cheaply. Default: applies to every profile. */
	default boolean appliesToProfile(String profileId) {
		return true;
	}
}
