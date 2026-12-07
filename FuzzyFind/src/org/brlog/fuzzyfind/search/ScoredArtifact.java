package org.brlog.fuzzyfind.search;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import org.brlog.fuzzyfind.model.ArtifactRecord;

/** A matching record with its score (higher is better) and the ranges to highlight. Natural order: best first. */
public final class ScoredArtifact implements Comparable<ScoredArtifact> {
	private final ArtifactRecord record;
	private final int score;
	private final List<MatchRange> matchRanges;

	public ScoredArtifact(ArtifactRecord record, int score, List<MatchRange> matchRanges) {
		this.record = Objects.requireNonNull(record, "record");
		this.score = score;
		this.matchRanges = matchRanges == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(matchRanges));
	}

	public ArtifactRecord record() {
		return record;
	}

	public int score() {
		return score;
	}

	/** Unmodifiable; empty for filter-only queries. */
	public List<MatchRange> matchRanges() {
		return matchRanges;
	}

	/** Higher score first; ties broken by the record's natural order (deterministic). */
	@Override
	public int compareTo(ScoredArtifact o) {
		int c = Integer.compare(o.score, score);
		return c != 0 ? c : record.compareTo(o.record);
	}

	@Override
	public boolean equals(Object o) {
		if (this == o) {
			return true;
		}
		if (!(o instanceof ScoredArtifact)) {
			return false;
		}
		ScoredArtifact s = (ScoredArtifact) o;
		return score == s.score && record.equals(s.record) && matchRanges.equals(s.matchRanges);
	}

	@Override
	public int hashCode() {
		return Objects.hash(record, score, matchRanges);
	}

	@Override
	public String toString() {
		return "ScoredArtifact[" + score + " " + record.id() + "]";
	}
}
