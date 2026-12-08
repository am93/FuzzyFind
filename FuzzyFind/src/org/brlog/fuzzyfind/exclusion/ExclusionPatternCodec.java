package org.brlog.fuzzyfind.exclusion;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Versioned, order-preserving single-string encoding of the exclusion list (stored in one preference value).
 *
 * <pre>
 * value   := "" | "v1" entry*
 * entry   := ";" flag escaped-pattern        flag := "+" (enabled) | "-" (disabled)
 * escape  := "\\" for backslash, "\;" for semicolon, "\n" for LF, "\r" for CR
 * </pre>
 *
 * Every string round-trips, whatever characters the regex contains. Decoding never throws: damaged or unknown parts are
 * skipped and reported in {@link Decoded#warnings()} (the stored value is left untouched until the user saves again).
 */
public final class ExclusionPatternCodec {
	public static final String VERSION_PREFIX = "v1"; //$NON-NLS-1$

	private ExclusionPatternCodec() {
	}

	public static String encode(List<ExclusionEntry> entries) {
		if (entries == null || entries.isEmpty()) {
			return ""; //$NON-NLS-1$
		}
		StringBuilder sb = new StringBuilder(VERSION_PREFIX);
		for (ExclusionEntry e : entries) {
			sb.append(';').append(e.isEnabled() ? '+' : '-');
			String p = e.pattern();
			for (int i = 0; i < p.length(); i++) {
				char c = p.charAt(i);
				switch (c) {
				case '\\':
					sb.append("\\\\"); //$NON-NLS-1$
					break;
				case ';':
					sb.append("\\;"); //$NON-NLS-1$
					break;
				case '\n':
					sb.append("\\n"); //$NON-NLS-1$
					break;
				case '\r':
					sb.append("\\r"); //$NON-NLS-1$
					break;
				default:
					sb.append(c);
				}
			}
		}
		return sb.toString();
	}

	public static Decoded decode(String value) {
		List<ExclusionEntry> out = new ArrayList<>();
		List<String> warnings = new ArrayList<>();
		if (value == null || value.isBlank()) {
			return new Decoded(out, warnings);
		}
		if (!value.startsWith(VERSION_PREFIX) || value.length() > 2 && value.charAt(2) != ';') {
			warnings.add("The stored exclusion list has an unknown format and was ignored."); //$NON-NLS-1$
			return new Decoded(out, warnings);
		}
		int i = 2;
		int n = value.length();
		while (i < n) {
			i++; // the ';' that starts an entry
			StringBuilder cur = new StringBuilder();
			while (i < n && value.charAt(i) != ';') {
				char c = value.charAt(i);
				if (c == '\\' && i + 1 < n) {
					char d = value.charAt(i + 1);
					if (d == '\\' || d == ';') {
						cur.append(d);
						i += 2;
						continue;
					} else if (d == 'n') {
						cur.append('\n');
						i += 2;
						continue;
					} else if (d == 'r') {
						cur.append('\r');
						i += 2;
						continue;
					}
				}
				cur.append(c);
				i++;
			}
			if (cur.length() < 2 || cur.charAt(0) != '+' && cur.charAt(0) != '-') {
				warnings.add("A damaged entry of the stored exclusion list was skipped."); //$NON-NLS-1$
				continue;
			}
			out.add(new ExclusionEntry(cur.substring(1), cur.charAt(0) == '+'));
		}
		return new Decoded(out, warnings);
	}

	/** Result of {@link #decode(String)}. */
	public static final class Decoded {
		private final List<ExclusionEntry> entries;
		private final List<String> warnings;

		Decoded(List<ExclusionEntry> entries, List<String> warnings) {
			this.entries = Collections.unmodifiableList(entries);
			this.warnings = Collections.unmodifiableList(warnings);
		}

		public List<ExclusionEntry> entries() {
			return entries;
		}

		public List<String> warnings() {
			return warnings;
		}
	}
}
