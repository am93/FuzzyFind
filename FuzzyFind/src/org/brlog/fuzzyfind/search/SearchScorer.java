package org.brlog.fuzzyfind.search;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.ArtifactType;

/**
 * Scores records against one parsed query; see {@code docs/SEARCH.md} for the tiers. Single-threaded scratch state:
 * one instance per search call.
 */
final class SearchScorer {

	// tier bases (strictly separated; bonuses stay below the gap to the next tier)
	static final int EXACT_NAME = 10000;
	static final int EXACT_NAME_NORMALIZED = 9800;
	static final int EXACT_QUALIFIED = 9000;
	static final int NAME_PREFIX = 8000;
	static final int WORD_START = 7000;
	static final int SEGMENTS = 6000;
	static final int NAME_SUBSTRING = 5100;
	static final int SUBSEQUENCE = 4200;
	static final int QN_PREFIX = 3900;
	static final int QN_SUBSTRING = 3800;
	static final int QN_COMPACT = 3700;
	static final int TYPO = 3000;
	static final int PACKAGE = 1500;
	static final int DESCRIPTION = 1000;
	static final int TYPE = 800;

	private final String qlow;
	private final char[] qc;
	private final int qn;
	private final int m;
	private final int[] qs;
	private final int[] qe;
	private final String[] qt;
	private final long qmask;
	private final long[] tmask;
	private final int[] tedit;
	private final int edit;

	private final CompactText name = new CompactText();
	private final CompactText qnc = new CompactText();
	private final CompactText tmp = new CompactText();
	private int[][] rows = new int[3][64];
	private final Map<String, boolean[]> typeHits = new HashMap<>();

	private boolean collect;
	private List<MatchRange> cur = new ArrayList<>();
	private List<MatchRange> bestRanges = new ArrayList<>();
	private int bestScore;

	SearchScorer(String text) {
		StringBuilder low = new StringBuilder(text.length());
		for (int i = 0; i < text.length(); i++) {
			low.append(Character.toLowerCase(text.charAt(i)));
		}
		this.qlow = low.toString();
		CompactText q = new CompactText();
		q.build(text);
		this.qn = q.n;
		this.qc = java.util.Arrays.copyOf(q.c, q.n);
		this.m = q.tn;
		this.qs = java.util.Arrays.copyOf(q.tokS, q.tn);
		this.qe = java.util.Arrays.copyOf(q.tokE, q.tn);
		this.qt = new String[m];
		this.tmask = new long[m];
		this.tedit = new int[m];
		for (int i = 0; i < m; i++) {
			qt[i] = new String(qc, qs[i], qe[i] - qs[i]);
			tmask[i] = SearchData.mask(qt[i]);
			tedit[i] = editLimit(qt[i].length());
		}
		this.qmask = SearchData.mask(new String(qc));
		this.edit = editLimit(qn);
	}

	static int editLimit(int len) {
		return len >= 8 ? 2 : len >= 4 ? 1 : 0;
	}

	/** Cheap necessary condition from the per-record character masks. */
	boolean pass(long nm, long am) {
		if (qn == 0) {
			return true;
		}
		if (m <= 1) {
			return (qmask & ~am) == 0 || Long.bitCount(qmask & ~nm) <= edit;
		}
		for (int i = 0; i < m; i++) {
			if ((tmask[i] & ~am) != 0 && Long.bitCount(tmask[i] & ~nm) > tedit[i]) {
				return false;
			}
		}
		return true;
	}

	List<MatchRange> ranges() {
		return bestRanges;
	}

	/** @return score or -1 if the record does not match; with {@code collect} also fills {@link #ranges()} */
	int score(ArtifactRecord r, long nm, long qnm, long am, boolean collect) {
		this.collect = collect;
		this.bestScore = -1;
		this.bestRanges = new ArrayList<>();
		cur.clear();
		String nameText = r.displayName();
		String qual = r.id().qualifiedName();
		if (qn == 0) {
			return rawOnly(r, nameText, qual);
		}
		if (nameText.equalsIgnoreCase(qlow)) {
			markRaw(MatchField.NAME, 0, nameText.length());
			return consider(EXACT_NAME);
		}
		boolean nameOk = (qmask & ~nm) == 0;
		boolean built = false;
		if (nameOk) {
			name.build(nameText);
			built = true;
			if (name.n == qn && regionEq(name.c, 0, qc, 0, qn)) {
				markName(0, qn);
				return consider(EXACT_NAME_NORMALIZED);
			}
		}
		if ((qmask & ~qnm) == 0 && qual.equalsIgnoreCase(qlow)) {
			markRaw(MatchField.QUALIFIED_NAME, 0, qual.length());
			return consider(EXACT_QUALIFIED);
		}
		if (nameOk) {
			if (name.n >= qn && regionEq(name.c, 0, qc, 0, qn)) {
				markName(0, qn);
				return consider(NAME_PREFIX + 400 * qn / name.n);
			}
			if (m == 1) {
				for (int t = 1; t < name.tn; t++) {
					int p = name.tokS[t];
					if (name.n - p >= qn && regionEq(name.c, p, qc, 0, qn)) {
						markName(p, p + qn);
						return consider(WORD_START + 400 * qn / name.n - Math.min(t, 20) * 5);
					}
				}
			}
		}
		if (m >= 2) {
			cur.clear();
			int x = crossField(r, nm, qnm, am, qual);
			if (x >= 0) {
				consider(x);
				if (bestScore >= SUBSEQUENCE + 800) {
					return bestScore;
				}
			}
		}
		if (nameOk) {
			if (m == 1 && qn >= 4) {
				cur.clear();
				int s = segments();
				if (s >= 0) {
					consider(s);
					return bestScore;
				}
			}
			cur.clear();
			int idx = indexOf(name.c, name.n, qc, qn);
			if (idx >= 0) {
				markName(idx, idx + qn);
				return consider(NAME_SUBSTRING + 200 * qn / name.n - Math.min(idx, 30) * 3);
			}
			if (qn >= 3) {
				cur.clear();
				int s = subsequence();
				if (s >= 0) {
					return consider(s);
				}
			}
		}
		if ((qmask & ~qnm) == 0) {
			cur.clear();
			int i = indexOfIgnoreCase(qual, qlow);
			if (i >= 0) {
				markRaw(MatchField.QUALIFIED_NAME, i, i + qlow.length());
				return consider(i == 0 ? QN_PREFIX : QN_SUBSTRING);
			}
			qnc.build(qual);
			int ci = indexOf(qnc.c, qnc.n, qc, qn);
			if (ci >= 0) {
				markCompact(qnc, MatchField.QUALIFIED_NAME, ci, ci + qn);
				return consider(QN_COMPACT);
			}
		}
		if (m == 1 && qn >= 4 && Long.bitCount(qmask & ~nm) <= edit) {
			if (!built) {
				name.build(nameText);
			}
			cur.clear();
			int s = typoWhole();
			if (s >= 0) {
				return consider(s);
			}
		}
		if (bestScore >= 0) {
			return bestScore;
		}
		return lowTiers(r);
	}

	private int lowTiers(ArtifactRecord r) {
		String pkg = r.id().packageName();
		cur.clear();
		int i = indexOfIgnoreCase(pkg, qlow);
		if (i >= 0) {
			markRaw(MatchField.PACKAGE, i, i + qlow.length());
			return consider(PACKAGE + (i == 0 ? 100 : 0));
		}
		String d = r.description();
		if (!d.isEmpty()) {
			i = indexOfIgnoreCase(d, qlow);
			if (i >= 0) {
				markRaw(MatchField.DESCRIPTION, i, i + qlow.length());
				return consider(DESCRIPTION);
			}
		}
		if (m >= 1 && typeHit(r.type(), 0) && (m == 1 || typeHit(r.type(), m - 1))) {
			return consider(TYPE);
		}
		return -1;
	}

	private int rawOnly(ArtifactRecord r, String nameText, String qual) {
		int i = indexOfIgnoreCase(nameText, qlow);
		if (i >= 0) {
			markRaw(MatchField.NAME, i, i + qlow.length());
			return consider(NAME_SUBSTRING);
		}
		i = indexOfIgnoreCase(qual, qlow);
		if (i >= 0) {
			markRaw(MatchField.QUALIFIED_NAME, i, i + qlow.length());
			return consider(QN_SUBSTRING);
		}
		return lowTiers(r);
	}

	// ------------------------------------------------------------ tiers

	/** Query split into 2-4 pieces (each >= 2 chars) that are prefixes of distinct name words, in any order. */
	private int segments() {
		segTok = new int[4];
		segLen = new int[4];
		segPos = new int[4];
		if (!seg(0, 0, 0)) {
			return -1;
		}
		int pieces = segDepth;
		for (int k = 0; k < pieces; k++) {
			int p = name.tokS[segTok[k]];
			markName(p, p + segLen[k]);
		}
		return SEGMENTS + 300 * qn / name.n + (pieces == 2 ? 50 : 0);
	}

	private int[] segTok;
	private int[] segLen;
	private int[] segPos;
	private int segDepth;

	private boolean seg(int qpos, int used, int depth) {
		if (qpos == qn) {
			segDepth = depth;
			return depth >= 2;
		}
		if (depth == 4) {
			return false;
		}
		int tn = Math.min(name.tn, 30);
		for (int t = 0; t < tn; t++) {
			if ((used >> t & 1) != 0) {
				continue;
			}
			int s = name.tokS[t];
			int tl = name.tokE[t] - s;
			int lcp = 0;
			while (lcp < tl && qpos + lcp < qn && name.c[s + lcp] == qc[qpos + lcp]) {
				lcp++;
			}
			for (int l = lcp; l >= 2; l--) {
				int rem = qn - qpos - l;
				if (rem == 1) {
					continue;
				}
				segTok[depth] = t;
				segLen[depth] = l;
				segPos[depth] = qpos;
				if (seg(qpos + l, used | 1 << t, depth + 1)) {
					return true;
				}
			}
		}
		return false;
	}

	/** In-order subsequence on the compact name, favouring word starts and runs. */
	private int subsequence() {
		int[] hits = new int[qn];
		int p = 0;
		for (int k = 0; k < qn; k++) {
			int i = indexOfChar(name.c, name.n, qc[k], p);
			if (i < 0) {
				return -1;
			}
			hits[k] = i;
			p = i + 1;
		}
		// improved alignment: continue runs, prefer a nearby word start
		int[] h2 = new int[qn];
		boolean ok = true;
		p = 0;
		for (int k = 0; k < qn && ok; k++) {
			int idx;
			if (k > 0 && p < name.n && name.c[p] == qc[k]) {
				idx = p;
			} else {
				int first = indexOfChar(name.c, name.n, qc[k], p);
				if (first < 0) {
					ok = false;
					break;
				}
				idx = first;
				for (int j = first; j < name.n && j <= first + 8; j++) {
					if (name.c[j] == qc[k] && name.ws[j]) {
						idx = j;
						break;
					}
				}
			}
			h2[k] = idx;
			p = idx + 1;
		}
		if (ok) {
			hits = h2;
		}
		int span = hits[qn - 1] - hits[0] + 1;
		if (span > 3 * qn + 4) {
			return -1;
		}
		int wsHits = 0;
		int consec = 0;
		for (int k = 0; k < qn; k++) {
			if (name.ws[hits[k]]) {
				wsHits++;
			}
			if (k > 0 && hits[k] == hits[k - 1] + 1) {
				consec++;
			}
		}
		int s = SUBSEQUENCE + 60 * Math.min(wsHits, 5) + 15 * Math.min(consec, 10) - Math.min(span - qn, 60)
				- Math.min(name.n, 100) / 4;
		s = Math.max(SUBSEQUENCE, Math.min(s, 4990));
		for (int k = 0; k < qn; k++) {
			markName(hits[k], hits[k] + 1);
		}
		return s;
	}

	/** Typo tolerance against name words and name prefixes. */
	private int typoWhole() {
		int bestD = edit + 1;
		int from = 0;
		int to = 0;
		for (int t = 0; t < name.tn; t++) {
			int tl = name.tokE[t] - name.tokS[t];
			if (Math.abs(tl - qn) > edit) {
				continue;
			}
			int d = osa(qc, 0, qn, name.c, name.tokS[t], tl, edit);
			if (d < bestD) {
				bestD = d;
				from = name.tokS[t];
				to = name.tokE[t];
			}
		}
		for (int l = Math.max(1, qn - edit); l <= qn + edit && l <= name.n; l++) {
			int d = osa(qc, 0, qn, name.c, 0, l, edit);
			if (d < bestD) {
				bestD = d;
				from = 0;
				to = l;
			}
		}
		if (bestD > edit) {
			return -1;
		}
		markName(from, to);
		return TYPO - 300 * bestD;
	}

	private int crossField(ArtifactRecord r, long nm, long qnm, long am, String qual) {
		boolean built = false;
		int total = 0;
		int used = 0;
		int prevTok = -1;
		boolean ordered = true;
		boolean allName = true;
		String pkg = null;
		for (int qi = 0; qi < m; qi++) {
			String t = qt[qi];
			long tm = tmask[qi];
			int s = -1;
			int ql = t.length();
			if ((tm & ~nm) == 0) {
				if (!built) {
					name.build(r.displayName());
					built = true;
				}
				int tt = -1;
				for (int k = 0; k < Math.min(name.tn, 30); k++) {
					if ((used >> k & 1) == 0 && name.tokE[k] - name.tokS[k] >= ql
							&& regionEq(name.c, name.tokS[k], qc, qs[qi], ql)) {
						tt = k;
						break;
					}
				}
				if (tt >= 0) {
					used |= 1 << tt;
					ordered &= tt > prevTok;
					prevTok = tt;
					markName(name.tokS[tt], name.tokS[tt] + ql);
					s = 100;
				} else {
					int idx = indexOfRange(name.c, name.n, qc, qs[qi], ql);
					if (idx >= 0) {
						markName(idx, idx + ql);
						s = 85;
					}
				}
			}
			if (s < 0) {
				allName = false;
				if ((tm & ~qnm) == 0) {
					int i = indexOfIgnoreCase(qual, t);
					if (i >= 0) {
						markRaw(MatchField.QUALIFIED_NAME, i, i + ql);
						s = 50;
					}
				}
			}
			if (s < 0 && tedit[qi] > 0 && Long.bitCount(tm & ~nm) <= tedit[qi]) {
				if (!built) {
					name.build(r.displayName());
					built = true;
				}
				for (int k = 0; k < name.tn && s < 0; k++) {
					int tl = name.tokE[k] - name.tokS[k];
					if (Math.abs(tl - ql) <= tedit[qi]
							&& osa(qc, qs[qi], ql, name.c, name.tokS[k], tl, tedit[qi]) <= tedit[qi]) {
						markName(name.tokS[k], name.tokE[k]);
						s = 45;
					}
				}
			}
			if (s < 0 && (tm & ~am) == 0) {
				if (pkg == null) {
					pkg = r.id().packageName();
				}
				int i = indexOfIgnoreCase(pkg, t);
				if (i >= 0) {
					markRaw(MatchField.PACKAGE, i, i + ql);
					s = 25;
				} else if (!r.description().isEmpty()) {
					i = indexOfIgnoreCase(r.description(), t);
					if (i >= 0) {
						markRaw(MatchField.DESCRIPTION, i, i + ql);
						s = 12;
					}
				}
				if (s < 0 && typeHit(r.type(), qi)) {
					s = 8;
				}
			}
			if (s < 0) {
				return -1;
			}
			total += s;
		}
		return 600 + (int) (64.0 * total / m) + (allName && ordered ? 150 : 0);
	}

	private boolean typeHit(ArtifactType type, int qi) {
		boolean[] hits = typeHits.get(type.id());
		if (hits == null) {
			hits = new boolean[Math.max(m, 1)];
			for (String text : new String[] { type.displayName(), type.id() }) {
				tmp.build(text);
				for (int q = 0; q < m; q++) {
					for (int t = 0; t < tmp.tn; t++) {
						int ql = qe[q] - qs[q];
						if (tmp.tokE[t] - tmp.tokS[t] >= ql && regionEq(tmp.c, tmp.tokS[t], qc, qs[q], ql)) {
							hits[q] = true;
						}
					}
				}
			}
			typeHits.put(type.id(), hits);
		}
		return qi < hits.length && hits[qi];
	}

	// ------------------------------------------------------------ marking

	private int consider(int s) {
		if (s > bestScore) {
			bestScore = s;
			if (collect) {
				bestRanges = new ArrayList<>(cur);
			}
		}
		cur.clear();
		return bestScore;
	}

	private void markRaw(MatchField f, int s, int e) {
		if (collect && e > s) {
			add(f, s, e);
		}
	}

	private void markName(int from, int to) {
		markCompact(name, MatchField.NAME, from, to);
	}

	private void markCompact(CompactText ct, MatchField f, int from, int to) {
		if (!collect) {
			return;
		}
		for (int k = from; k < to; k++) {
			add(f, ct.orig[k], ct.orig[k] + 1);
		}
	}

	private void add(MatchField f, int s, int e) {
		for (int i = cur.size() - 1; i >= 0; i--) {
			MatchRange r = cur.get(i);
			if (r.field() == f && r.start() <= e && s <= r.end()) {
				cur.set(i, new MatchRange(f, Math.min(r.start(), s), Math.max(r.end(), e)));
				return;
			}
		}
		cur.add(new MatchRange(f, s, e));
	}

	// ------------------------------------------------------------ primitives

	private static boolean regionEq(char[] a, int ao, char[] b, int bo, int len) {
		for (int i = 0; i < len; i++) {
			if (a[ao + i] != b[bo + i]) {
				return false;
			}
		}
		return true;
	}

	private static int indexOf(char[] hay, int hn, char[] needle, int nn) {
		return indexOfRange(hay, hn, needle, 0, nn);
	}

	private static int indexOfRange(char[] hay, int hn, char[] needle, int off, int nn) {
		for (int i = 0; i + nn <= hn; i++) {
			if (regionEq(hay, i, needle, off, nn)) {
				return i;
			}
		}
		return -1;
	}

	private static int indexOfChar(char[] a, int n, char c, int from) {
		for (int i = from; i < n; i++) {
			if (a[i] == c) {
				return i;
			}
		}
		return -1;
	}

	static int indexOfIgnoreCase(String hay, String needleLower) {
		int nl = needleLower.length();
		int hl = hay.length();
		if (nl == 0) {
			return -1;
		}
		char first = needleLower.charAt(0);
		outer: for (int i = 0; i + nl <= hl; i++) {
			if (Character.toLowerCase(hay.charAt(i)) != first) {
				continue;
			}
			for (int j = 1; j < nl; j++) {
				if (Character.toLowerCase(hay.charAt(i + j)) != needleLower.charAt(j)) {
					continue outer;
				}
			}
			return i;
		}
		return -1;
	}

	/** Optimal string alignment distance (Damerau-Levenshtein with adjacent transpositions), bounded by {@code max}. */
	private int osa(char[] a, int ao, int al, char[] b, int bo, int bl, int max) {
		if (Math.abs(al - bl) > max) {
			return max + 1;
		}
		if (rows[0].length < bl + 1) {
			rows = new int[3][bl + 16];
		}
		int[] p2 = rows[0];
		int[] p1 = rows[1];
		int[] cu = rows[2];
		for (int j = 0; j <= bl; j++) {
			p1[j] = j;
		}
		for (int i = 1; i <= al; i++) {
			cu[0] = i;
			int min = cu[0];
			char ca = a[ao + i - 1];
			for (int j = 1; j <= bl; j++) {
				char cb = b[bo + j - 1];
				int cost = ca == cb ? 0 : 1;
				int v = Math.min(Math.min(cu[j - 1] + 1, p1[j] + 1), p1[j - 1] + cost);
				if (i > 1 && j > 1 && ca == b[bo + j - 2] && a[ao + i - 2] == cb) {
					v = Math.min(v, p2[j - 2] + 1);
				}
				cu[j] = v;
				if (v < min) {
					min = v;
				}
			}
			if (min > max) {
				return max + 1;
			}
			int[] t = p2;
			p2 = p1;
			p1 = cu;
			cu = t;
		}
		return Math.min(p1[bl], max + 1);
	}
}
