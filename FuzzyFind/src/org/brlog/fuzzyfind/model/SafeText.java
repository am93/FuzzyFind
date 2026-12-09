package org.brlog.fuzzyfind.model;

/**
 * Sanitizing of server-supplied names before they leave the application (clipboard, parameter of a configured
 * command): a hostile or compromised server must not be able to smuggle line breaks, terminal escape sequences or
 * bidirectional-override characters into a place where the user may paste or execute it.
 */
public final class SafeText {
	/** Longest sanitized name; longer values are cut. */
	public static final int MAX_NAME_LENGTH = 512;

	private SafeText() {
	}

	/**
	 * Removes every control character (including CR, LF, TAB, ESC, DEL, C1), line/paragraph separators and Unicode
	 * format characters (zero width, bidi overrides) and caps the length at {@link #MAX_NAME_LENGTH}.
	 *
	 * @return never null; empty for null input
	 */
	public static String sanitizeName(String s) {
		if (s == null || s.isEmpty()) {
			return "";
		}
		StringBuilder sb = new StringBuilder(Math.min(s.length(), MAX_NAME_LENGTH));
		for (int i = 0; i < s.length() && sb.length() < MAX_NAME_LENGTH;) {
			int cp = s.codePointAt(i);
			i += Character.charCount(cp);
			if (isUnsafe(cp)) {
				continue;
			}
			if (sb.length() + Character.charCount(cp) > MAX_NAME_LENGTH) {
				break;
			}
			sb.appendCodePoint(cp);
		}
		return sb.toString();
	}

	private static boolean isUnsafe(int cp) {
		if (Character.isISOControl(cp)) {
			return true;
		}
		switch (Character.getType(cp)) {
		case Character.CONTROL:
		case Character.FORMAT:
		case Character.LINE_SEPARATOR:
		case Character.PARAGRAPH_SEPARATOR:
		case Character.SURROGATE:
		case Character.UNASSIGNED:
		case Character.PRIVATE_USE:
			return true;
		default:
			return false;
		}
	}
}
