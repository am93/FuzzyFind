package org.brlog.fuzzyfind.ui.model;

import java.util.ArrayList;
import java.util.List;

import org.brlog.fuzzyfind.search.ScoredArtifact;

/**
 * Display order of results. The default is the engine's relevance order; a column sort only applies after the user
 * clicked a header, and it is dropped again (back to relevance) by {@link #resetToRelevance()}, which the view calls
 * when the user types a new query.
 */
public final class ResultOrdering {
	private ResultColumn column;
	private boolean descending;

	/** Header click: first click sorts ascending, second descending, third returns to relevance. */
	public void toggle(ResultColumn c) {
		if (column != c) {
			column = c;
			descending = false;
		} else if (!descending) {
			descending = true;
		} else {
			column = null;
			descending = false;
		}
	}

	public void resetToRelevance() {
		column = null;
		descending = false;
	}

	public ResultColumn column() {
		return column;
	}

	public boolean isDescending() {
		return descending;
	}

	public boolean isRelevance() {
		return column == null;
	}

	/** @return the items unchanged (same order as given: relevance) or a sorted copy; stable for equal keys. */
	public List<ScoredArtifact> apply(List<ScoredArtifact> relevanceOrdered) {
		if (column == null) {
			return relevanceOrdered;
		}
		List<ScoredArtifact> l = new ArrayList<>(relevanceOrdered);
		java.util.Comparator<ScoredArtifact> c = column.comparator();
		l.sort(descending ? c.reversed() : c);
		return l;
	}
}
