package org.brlog.fuzzyfind.ui.model;

import java.util.ArrayList;
import java.util.List;

import org.brlog.fuzzyfind.search.MatchField;
import org.brlog.fuzzyfind.search.MatchRange;

/**
 * Turns {@link MatchRange}s of one field into disjoint, sorted style ranges {@code {start, length}} clamped to the
 * displayed text (the display text may differ from the text the engine matched, so ranges are clamped, never trusted).
 */
public final class HighlightRanges {
	private HighlightRanges() {
	}

	/**
	 * @param ranges   all ranges of a result (other fields are ignored)
	 * @param field    which field the shown text represents
	 * @param textLength length of the displayed text
	 * @param offset   characters to skip at the start of the displayed text (e.g. a prefix that is not part of the field)
	 * @return list of {start, length}, non-empty entries only, merged where adjacent or overlapping
	 */
	public static List<int[]> forField(List<MatchRange> ranges, MatchField field, int textLength, int offset) {
		List<int[]> raw = new ArrayList<>();
		for (MatchRange r : ranges) {
			if (r.field() != field) {
				continue;
			}
			int s = Math.max(0, r.start() + offset);
			int e = Math.min(textLength, r.end() + offset);
			if (e > s) {
				raw.add(new int[] { s, e });
			}
		}
		raw.sort((a, b) -> a[0] != b[0] ? Integer.compare(a[0], b[0]) : Integer.compare(a[1], b[1]));
		List<int[]> out = new ArrayList<>();
		for (int[] r : raw) {
			if (!out.isEmpty() && r[0] <= out.get(out.size() - 1)[1]) {
				int[] last = out.get(out.size() - 1);
				last[1] = Math.max(last[1], r[1]);
			} else {
				out.add(new int[] { r[0], r[1] });
			}
		}
		for (int[] r : out) {
			r[1] = r[1] - r[0]; // end -> length
		}
		return out;
	}

	/**
	 * Highlight for the Name column: NAME ranges apply to the name text directly; QUALIFIED_NAME ranges are
	 * mapped to the name when the text is the part after the colon of the qualified name.
	 */
	public static List<int[]> forName(List<MatchRange> ranges, String qualifiedName, String displayedName) {
		List<int[]> r = forField(ranges, MatchField.NAME, displayedName.length(), 0);
		if (!r.isEmpty()) {
			return r;
		}
		int colon = qualifiedName.indexOf(':');
		if (colon >= 0 && qualifiedName.substring(colon + 1).equals(displayedName)) {
			return forField(ranges, MatchField.QUALIFIED_NAME, displayedName.length(), -(colon + 1));
		}
		return r;
	}

	/**
	 * Highlight for the Path column. Qualified-name ranges map onto the path only when the path is the qualified
	 * name's namespace prefix with '.' replaced by '/' (same length, same offsets); otherwise nothing is highlighted
	 * rather than a wrong range.
	 */
	public static List<int[]> forPath(List<MatchRange> ranges, String qualifiedName, String namespace,
			String displayedPath) {
		if (namespace.isEmpty() || !qualifiedName.startsWith(namespace + ":") //$NON-NLS-1$
				|| !displayedPath.equals(namespace.replace('.', '/'))) {
			return List.of();
		}
		return forField(ranges, MatchField.QUALIFIED_NAME, displayedPath.length(), 0);
	}
}
