package org.brlog.fuzzyfind.prefs;

import java.util.ArrayList;
import java.util.List;

import org.brlog.fuzzyfind.model.ServerProfile;

/** Pure validation of profile form input. Errors block saving; warnings never do. */
public final class ProfileValidator {
	public enum Severity {
		ERROR, WARNING
	}

	public static final class Issue {
		public final Severity severity;
		public final String field;
		public final String message;

		Issue(Severity severity, String field, String message) {
			this.severity = severity;
			this.field = field;
			this.message = message;
		}

		@Override
		public String toString() {
			return severity + " " + field + ": " + message; //$NON-NLS-1$ //$NON-NLS-2$
		}
	}

	private ProfileValidator() {
	}

	/**
	 * @param port          text from the form
	 * @param hasCredentials true if a user name or password is (to be) used
	 */
	public static List<Issue> validate(String name, String host, String port, ServerProfile.Protocol protocol,
			boolean hasCredentials, String connectTimeoutSec, String readTimeoutSec) {
		List<Issue> l = new ArrayList<>();
		if (name == null || name.isBlank()) {
			l.add(new Issue(Severity.ERROR, "name", "Name must not be empty.")); //$NON-NLS-1$ //$NON-NLS-2$
		}
		if (host == null || host.isBlank()) {
			l.add(new Issue(Severity.ERROR, "host", "Host must not be empty.")); //$NON-NLS-1$ //$NON-NLS-2$
		} else {
			String bad = hostError(host);
			if (bad != null) {
				l.add(new Issue(Severity.ERROR, "host", bad)); //$NON-NLS-1$
			}
		}
		if (protocol == null) {
			l.add(new Issue(Severity.ERROR, "protocol", "Choose http or https.")); //$NON-NLS-1$ //$NON-NLS-2$
		}
		Integer p = parseInt(port);
		if (p == null || p < 1 || p > 65535) {
			l.add(new Issue(Severity.ERROR, "port", "Port must be a number from 1 to 65535.")); //$NON-NLS-1$ //$NON-NLS-2$
		}
		checkSeconds(l, "connectTimeout", "Connect timeout", connectTimeoutSec); //$NON-NLS-1$ //$NON-NLS-2$
		checkSeconds(l, "readTimeout", "Read timeout", readTimeoutSec); //$NON-NLS-1$ //$NON-NLS-2$
		if (protocol == ServerProfile.Protocol.HTTP && hasCredentials) {
			l.add(new Issue(Severity.WARNING, "protocol", //$NON-NLS-1$
					"http sends the user name and password unencrypted. Prefer https where the server allows it.")); //$NON-NLS-1$
		}
		return l;
	}

	private static final String HOST_HINT = "Host must be a bare host name, IPv4 address or [IPv6] address " //$NON-NLS-1$
			+ "(no scheme, port, path, credentials or special characters)."; //$NON-NLS-1$
	private static final java.util.regex.Pattern LABEL = java.util.regex.Pattern
			.compile("[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?"); //$NON-NLS-1$

	/**
	 * Strict syntax check of a host as typed or loaded from preferences (surrounding blanks are ignored).
	 *
	 * @return null if acceptable, else a message. Accepts ASCII DNS names (labels of letters, digits and '-',
	 *         at most 253 characters), IPv4 literals and bracketed IPv6 literals; rejects whitespace, control
	 *         characters, '%', '@', ':' outside an IPv6 literal, '/', '\\', '?', '#', and any scheme.
	 */
	public static String hostError(String host) {
		if (host == null || host.isBlank()) {
			return "Host must not be empty."; //$NON-NLS-1$
		}
		String h = host.trim();
		if (h.length() > 253) {
			return HOST_HINT;
		}
		for (int i = 0; i < h.length(); i++) {
			char c = h.charAt(i);
			if (c <= 0x20 || c >= 0x7f) {
				return HOST_HINT; // control characters, blanks and non-ASCII (use the punycode form)
			}
		}
		if (h.startsWith("[")) { //$NON-NLS-1$
			return h.endsWith("]") && isIpv6(h.substring(1, h.length() - 1)) ? null : HOST_HINT; //$NON-NLS-1$
		}
		for (String label : h.split("\\.", -1)) { //$NON-NLS-1$
			if (!LABEL.matcher(label).matches()) {
				return HOST_HINT;
			}
		}
		return null;
	}

	private static boolean isIpv6(String a) {
		if (a.isEmpty() || a.length() > 45 || !a.matches("[0-9A-Fa-f:.]+")) { //$NON-NLS-1$
			return false;
		}
		int dbl = a.indexOf("::"); //$NON-NLS-1$
		if (dbl >= 0 && a.indexOf("::", dbl + 1) >= 0) { //$NON-NLS-1$
			return false;
		}
		if (a.contains(":::")) { //$NON-NLS-1$
			return false;
		}
		String[] groups = a.split(":", -1); //$NON-NLS-1$
		int count = 0;
		for (int i = 0; i < groups.length; i++) {
			String g = groups[i];
			if (g.isEmpty()) {
				boolean edge = i == 0 || i == groups.length - 1;
				if (!edge && dbl < 0) {
					return false;
				}
				continue;
			}
			if (g.indexOf('.') >= 0) {
				if (i != groups.length - 1 || !g.matches("(?:\\d{1,3}\\.){3}\\d{1,3}")) { //$NON-NLS-1$
					return false;
				}
				for (String o : g.split("\\.")) { //$NON-NLS-1$
					if (Integer.parseInt(o) > 255) {
						return false;
					}
				}
				count += 2;
			} else {
				if (g.length() > 4) {
					return false;
				}
				count++;
			}
		}
		if (dbl < 0) {
			return count == 8 && !a.startsWith(":") && !a.endsWith(":"); //$NON-NLS-1$ //$NON-NLS-2$
		}
		return count < 8;
	}

	public static boolean hasErrors(List<Issue> issues) {
		for (Issue i : issues) {
			if (i.severity == Severity.ERROR) {
				return true;
			}
		}
		return false;
	}

	private static void checkSeconds(List<Issue> l, String field, String label, String text) {
		Integer v = parseInt(text);
		if (v == null || v < 1 || v > 3600) {
			l.add(new Issue(Severity.ERROR, field, label + " must be 1 to 3600 seconds.")); //$NON-NLS-1$
		}
	}

	private static Integer parseInt(String s) {
		try {
			return s == null ? null : Integer.valueOf(s.trim());
		} catch (NumberFormatException e) {
			return null;
		}
	}
}
