package org.brlog.fuzzyfind.ui.probe;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Heuristics that decide which bundles and commands of a workbench are worth listing in the Designer integration
 * report. They are guesses to narrow a large list down, not knowledge about Designer. SWT-free.
 */
public final class ProbeFilter {
	/** Words that make a command interesting when they appear as a whole word or word prefix in its id, name or category. */
	static final Set<String> COMMAND_PREFIXES = Set.of("open", "navigate", "navigation", "find", "element", "node", //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$ //$NON-NLS-6$
			"service", "package", "integration", "softwareag", "webmethods", "goto"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$ //$NON-NLS-6$
	/** Short words matched only as a whole word ("go" must not match "google" or "category"). */
	static final Set<String> COMMAND_WORDS = Set.of("go", "wm"); //$NON-NLS-1$ //$NON-NLS-2$

	private ProbeFilter() {
	}

	/** Splits on non-alphanumerics and lower/upper camel case boundaries; tokens are lower case. */
	static List<String> tokens(String text) {
		List<String> out = new ArrayList<>();
		if (text == null) {
			return out;
		}
		StringBuilder cur = new StringBuilder();
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (!Character.isLetterOrDigit(c)) {
				flush(cur, out);
			} else {
				if (Character.isUpperCase(c) && cur.length() > 0 && Character.isLowerCase(cur.charAt(cur.length() - 1))) {
					flush(cur, out);
				}
				cur.append(c);
			}
		}
		flush(cur, out);
		return out;
	}

	private static void flush(StringBuilder cur, List<String> out) {
		if (cur.length() > 0) {
			out.add(cur.toString().toLowerCase(Locale.ROOT));
			cur.setLength(0);
		}
	}

	/** True if the command id, name or category suggests an open/navigate/find-like or Software AG related command. */
	public static boolean isInterestingCommand(String id, String name, String category) {
		return matches(id) || matches(name) || matches(category);
	}

	private static boolean matches(String text) {
		for (String t : tokens(text)) {
			if (COMMAND_WORDS.contains(t)) {
				return true;
			}
			for (String p : COMMAND_PREFIXES) {
				if (t.startsWith(p)) {
					return true;
				}
			}
		}
		return false;
	}

	/** True if the bundle's symbolic name, vendor or name suggests webMethods / Software AG / IBM / wm. */
	public static boolean isVendorBundle(String symbolicName, String vendor, String name) {
		if (symbolicName != null && symbolicName.startsWith("com.ibm.icu")) { // ICU ships with every Eclipse //$NON-NLS-1$
			return false;
		}
		return vendorText(vendor) || vendorText(name) || vendorText(symbolicName);
	}

	private static boolean vendorText(String text) {
		if (text == null || text.isEmpty()) {
			return false;
		}
		String low = text.toLowerCase(Locale.ROOT);
		if (low.contains("webmethods") || low.contains("softwareag") || low.contains("software ag") //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
				|| low.contains("software-ag")) { //$NON-NLS-1$
			return true;
		}
		for (String t : tokens(text)) {
			if (t.equals("wm") || t.equals("ibm")) { //$NON-NLS-1$ //$NON-NLS-2$
				return true;
			}
		}
		return false;
	}
}
