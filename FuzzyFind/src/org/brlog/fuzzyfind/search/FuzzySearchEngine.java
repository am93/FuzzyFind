package org.brlog.fuzzyfind.search;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.WeakHashMap;

import org.brlog.fuzzyfind.connector.CancellationToken;
import org.brlog.fuzzyfind.index.ArtifactIndex;
import org.brlog.fuzzyfind.model.ArtifactRecord;

/**
 * Pure-JDK fuzzy search over {@link ArtifactIndex} views; scoring tiers are documented in {@code docs/SEARCH.md}.
 * Stateless apart from a weak cache of per-index search data (keyed by the identity of the immutable index), so one
 * instance can be shared by all threads.
 */
public final class FuzzySearchEngine implements SearchEngine {

	private static final int CANCEL_CHECK_MASK = 0xFFF;

	private static final Map<ArtifactIndex, SearchData> CACHE = Collections.synchronizedMap(new WeakHashMap<>());
	private static final Object BUILD_LOCK = new Object();

	public FuzzySearchEngine() {
	}

	/** Builds (and caches) the search data of an index ahead of the first query, e.g. right after a scan. */
	public void prepare(ArtifactIndex index) {
		data(index);
	}

	private static SearchData data(ArtifactIndex index) {
		SearchData d = CACHE.get(index);
		if (d != null && d.recs.length == index.size()) {
			return d;
		}
		synchronized (BUILD_LOCK) {
			d = CACHE.get(index);
			if (d == null || d.recs.length != index.size()) {
				d = SearchData.build(index);
				CACHE.put(index, d);
			}
			return d;
		}
	}

	private static final class Cand {
		final ArtifactRecord rec;
		final SearchData data;
		final int idx;
		final int score;

		Cand(ArtifactRecord rec, SearchData data, int idx, int score) {
			this.rec = rec;
			this.data = data;
			this.idx = idx;
			this.score = score;
		}
	}

	/** Best first: score desc, name (case-insensitive), type id, qualified name, profile id, package. */
	private static final Comparator<Cand> BEST_FIRST = (a, b) -> {
		int c = Integer.compare(b.score, a.score);
		if (c != 0) {
			return c;
		}
		c = String.CASE_INSENSITIVE_ORDER.compare(a.rec.displayName(), b.rec.displayName());
		if (c != 0) {
			return c;
		}
		c = a.rec.type().id().compareTo(b.rec.type().id());
		if (c != 0) {
			return c;
		}
		c = a.rec.id().qualifiedName().compareTo(b.rec.id().qualifiedName());
		if (c != 0) {
			return c;
		}
		c = a.rec.id().profileId().compareTo(b.rec.id().profileId());
		if (c != 0) {
			return c;
		}
		return a.rec.id().packageName().compareTo(b.rec.id().packageName());
	};

	@Override
	public SearchResult search(SearchQuery query, Collection<? extends ArtifactIndex> indexes, CancellationToken cancel) {
		long t0 = System.nanoTime();
		CancellationToken token = cancel == null ? CancellationToken.NONE : cancel;
		SearchScorer scorer = query.text().isEmpty() ? null : new SearchScorer(query.text());
		int limit = query.limit();
		PriorityQueue<Cand> heap = new PriorityQueue<>(Math.min(limit, 1024) + 1, BEST_FIRST.reversed());
		long total = 0;
		boolean cancelled = token.isCancelled();
		int tick = 0;
		if (!cancelled) {
			outer: for (ArtifactIndex index : indexes) {
				if (!query.acceptsProfile(index.profileId())) {
					continue;
				}
				SearchData d = data(index);
				ArtifactRecord[] recs = d.recs;
				for (int i = 0; i < recs.length; i++) {
					if ((++tick & CANCEL_CHECK_MASK) == 0 && token.isCancelled()) {
						cancelled = true;
						break outer;
					}
					if (scorer != null && !scorer.pass(d.nameMask[i], d.allMask[i])) {
						continue;
					}
					ArtifactRecord r = recs[i];
					if (!query.acceptsRecord(r)) {
						continue;
					}
					int s = 0;
					if (scorer != null) {
						s = scorer.score(r, d.nameMask[i], d.qnMask[i], d.allMask[i], false);
						if (s < 0) {
							continue;
						}
					}
					total++;
					if (heap.size() < limit) {
						heap.add(new Cand(r, d, i, s));
					} else {
						Cand worst = heap.peek();
						if (s < worst.score) {
							continue;
						}
						Cand c = new Cand(r, d, i, s);
						if (BEST_FIRST.compare(c, worst) < 0) {
							heap.poll();
							heap.add(c);
						}
					}
				}
			}
		}
		List<Cand> top = new ArrayList<>(heap);
		top.sort(BEST_FIRST);
		List<ScoredArtifact> items = new ArrayList<>(top.size());
		for (Cand c : top) {
			List<MatchRange> ranges = List.of();
			if (scorer != null) {
				scorer.score(c.rec, c.data.nameMask[c.idx], c.data.qnMask[c.idx], c.data.allMask[c.idx], true);
				ranges = scorer.ranges();
			}
			items.add(new ScoredArtifact(c.rec, c.score, ranges));
		}
		return new SearchResult(items, (int) Math.min(total, Integer.MAX_VALUE), cancelled, System.nanoTime() - t0);
	}
}
