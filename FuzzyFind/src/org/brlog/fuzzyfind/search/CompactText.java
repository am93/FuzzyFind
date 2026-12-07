package org.brlog.fuzzyfind.search;

/**
 * Reusable scratch structure: the letters and digits of a text in lower case ("compact" form, separators removed),
 * with the original index of every compact character and the word (token) boundaries. Words split at separators,
 * lower-to-upper camel case changes ({@code getCustomer}), acronym ends ({@code XMLParser} to XML, Parser) and
 * letter/digit changes ({@code INT2327} to INT, 2327). Not thread-safe; one instance per scorer.
 */
final class CompactText {
	char[] c = new char[64];
	int[] orig = new int[64];
	boolean[] ws = new boolean[64];
	int n;
	int[] tokS = new int[16];
	int[] tokE = new int[16];
	int tn;

	void build(String s) {
		n = 0;
		tn = 0;
		int len = s.length();
		if (c.length < len) {
			int cap = Math.max(len, c.length * 2);
			c = new char[cap];
			orig = new int[cap];
			ws = new boolean[cap];
		}
		for (int i = 0; i < len; i++) {
			char ch = s.charAt(i);
			if (!Character.isLetterOrDigit(ch)) {
				continue;
			}
			boolean start;
			if (i == 0) {
				start = true;
			} else {
				char prev = s.charAt(i - 1);
				start = !Character.isLetterOrDigit(prev)
						|| boundary(prev, ch, i + 1 < len ? s.charAt(i + 1) : 0);
			}
			if (start) {
				if (tn == tokS.length) {
					tokS = java.util.Arrays.copyOf(tokS, tn * 2);
					tokE = java.util.Arrays.copyOf(tokE, tn * 2);
				}
				if (tn > 0) {
					tokE[tn - 1] = n;
				}
				tokS[tn++] = n;
			}
			c[n] = Character.toLowerCase(ch);
			orig[n] = i;
			ws[n] = start;
			n++;
		}
		if (tn > 0) {
			tokE[tn - 1] = n;
		}
	}

	private static boolean boundary(char prev, char cur, char next) {
		if (Character.isDigit(cur) != Character.isDigit(prev)) {
			return true;
		}
		if (Character.isLowerCase(prev) && Character.isUpperCase(cur)) {
			return true;
		}
		return Character.isUpperCase(prev) && Character.isUpperCase(cur) && next != 0 && Character.isLowerCase(next);
	}

	int tokenLength(int t) {
		return tokE[t] - tokS[t];
	}
}
