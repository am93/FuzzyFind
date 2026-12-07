package org.brlog.fuzzyfind.search;

import java.util.Objects;

/** Half-open character range {@code [start, end)} in the text of {@code field}, for highlighting. */
public record MatchRange(MatchField field, int start, int end) {
	public MatchRange {
		Objects.requireNonNull(field, "field");
		if (start < 0 || end < start) {
			throw new IllegalArgumentException("bad range " + start + ".." + end);
		}
	}
}
