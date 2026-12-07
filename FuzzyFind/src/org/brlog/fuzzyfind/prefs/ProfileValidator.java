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
		} else if (host.trim().matches(".*[\\s/\\\\@?#].*") || host.contains("://")) { //$NON-NLS-1$ //$NON-NLS-2$
			l.add(new Issue(Severity.ERROR, "host", //$NON-NLS-1$
					"Host must be a bare host name or address (no scheme, path or credentials).")); //$NON-NLS-1$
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
