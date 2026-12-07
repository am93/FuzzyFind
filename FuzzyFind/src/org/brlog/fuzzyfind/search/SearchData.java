package org.brlog.fuzzyfind.search;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.brlog.fuzzyfind.index.ArtifactIndex;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.ArtifactType;

/**
 * Per-index search data built once per immutable {@link ArtifactIndex}: the records as an array plus three 64-bit
 * character masks per record (name; qualified name + namespace; everything searchable) used as a prefilter.
 */
final class SearchData {
	final ArtifactRecord[] recs;
	final long[] nameMask;
	final long[] qnMask;
	final long[] allMask;

	private SearchData(ArtifactRecord[] recs, long[] nameMask, long[] qnMask, long[] allMask) {
		this.recs = recs;
		this.nameMask = nameMask;
		this.qnMask = qnMask;
		this.allMask = allMask;
	}

	static SearchData build(ArtifactIndex index) {
		List<ArtifactRecord> list = new ArrayList<>(Math.max(16, index.size()));
		for (ArtifactRecord r : index) {
			list.add(r);
		}
		int n = list.size();
		ArtifactRecord[] recs = list.toArray(new ArtifactRecord[0]);
		long[] nm = new long[n];
		long[] qm = new long[n];
		long[] am = new long[n];
		Map<ArtifactType, Long> typeMasks = new HashMap<>();
		String lastPkg = null;
		long lastPkgMask = 0;
		for (int i = 0; i < n; i++) {
			ArtifactRecord r = recs[i];
			long name = mask(r.displayName());
			long qn = mask(r.id().qualifiedName()) | mask(r.namespace());
			String pkg = r.id().packageName();
			if (pkg != lastPkg) {
				lastPkg = pkg;
				lastPkgMask = mask(pkg);
			}
			Long tm = typeMasks.get(r.type());
			if (tm == null) {
				tm = mask(r.type().displayName()) | mask(r.type().id());
				typeMasks.put(r.type(), tm);
			}
			nm[i] = name;
			qm[i] = qn;
			am[i] = name | qn | lastPkgMask | tm | mask(r.description());
		}
		return new SearchData(recs, nm, qm, am);
	}

	/** Letters and digits only (case-insensitive); non-ASCII letters fold into the upper 28 bits. */
	static long mask(String s) {
		long m = 0;
		for (int i = 0, n = s.length(); i < n; i++) {
			char c = s.charAt(i);
			if (c >= 'a' && c <= 'z') {
				m |= 1L << (c - 'a');
			} else if (c >= 'A' && c <= 'Z') {
				m |= 1L << (c - 'A');
			} else if (c >= '0' && c <= '9') {
				m |= 1L << (26 + c - '0');
			} else if (c >= 128 && Character.isLetterOrDigit(c)) {
				m |= 1L << (36 + Character.toLowerCase(c) % 28);
			}
		}
		return m;
	}
}
