package org.brlog.fuzzyfind.prefs;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import org.brlog.fuzzyfind.model.ServerProfile;

/**
 * Versioned text encoding of the profile list ({@code java.util.Properties} syntax, so every character is escaped
 * safely). Contains only non-secret fields. Unreadable entries are skipped, never fatal.
 */
public final class ProfileCodec {
	public static final int VERSION = 1;
	private static final String SEP = "\n"; //$NON-NLS-1$

	private ProfileCodec() {
	}

	public static String encode(List<ServerProfile> profiles, String lastSelectedId) {
		Properties p = new Properties();
		p.setProperty("version", Integer.toString(VERSION)); //$NON-NLS-1$
		p.setProperty("count", Integer.toString(profiles.size())); //$NON-NLS-1$
		if (lastSelectedId != null) {
			p.setProperty("lastSelected", lastSelectedId); //$NON-NLS-1$
		}
		int i = 0;
		for (ServerProfile s : profiles) {
			String k = "p" + i++ + "."; //$NON-NLS-1$ //$NON-NLS-2$
			p.setProperty(k + "id", s.id()); //$NON-NLS-1$
			p.setProperty(k + "name", s.name()); //$NON-NLS-1$
			p.setProperty(k + "protocol", s.protocol().name()); //$NON-NLS-1$
			p.setProperty(k + "host", s.host()); //$NON-NLS-1$
			p.setProperty(k + "port", Integer.toString(s.port())); //$NON-NLS-1$
			p.setProperty(k + "user", s.username()); //$NON-NLS-1$
			p.setProperty(k + "connectTimeout", Integer.toString(s.connectTimeoutMillis())); //$NON-NLS-1$
			p.setProperty(k + "readTimeout", Integer.toString(s.readTimeoutMillis())); //$NON-NLS-1$
			p.setProperty(k + "excluded", String.join(SEP, s.excludedPackages())); //$NON-NLS-1$
		}
		StringWriter w = new StringWriter();
		try {
			p.store(w, null);
		} catch (IOException e) {
			throw new IllegalStateException(e); // cannot happen for a StringWriter
		}
		return w.toString();
	}

	/** Decoded document. */
	public static final class Decoded {
		public final List<ServerProfile> profiles;
		public final String lastSelectedId;
		/** Number of stored profiles that were skipped because they were damaged or failed validation. */
		public final int skipped;

		Decoded(List<ServerProfile> profiles, String lastSelectedId) {
			this(profiles, lastSelectedId, 0);
		}

		Decoded(List<ServerProfile> profiles, String lastSelectedId, int skipped) {
			this.profiles = profiles;
			this.lastSelectedId = lastSelectedId;
			this.skipped = skipped;
		}
	}

	/** @param document may be null or garbage: the result is then empty */
	public static Decoded decode(String document) {
		List<ServerProfile> out = new ArrayList<>();
		if (document == null || document.isBlank()) {
			return new Decoded(out, null);
		}
		Properties p = new Properties();
		try {
			p.load(new StringReader(document));
		} catch (IOException | IllegalArgumentException e) {
			return new Decoded(out, null);
		}
		int version = parseInt(p.getProperty("version"), 0); //$NON-NLS-1$
		if (version < 1 || version > VERSION) {
			return new Decoded(out, null); // unknown future format: treat as absent, do not guess
		}
		int count = parseInt(p.getProperty("count"), 0); //$NON-NLS-1$
		int skipped = 0;
		for (int i = 0; i < count; i++) {
			String k = "p" + i + "."; //$NON-NLS-1$ //$NON-NLS-2$
			try {
				ServerProfile.Builder b = ServerProfile.builder().id(p.getProperty(k + "id")) //$NON-NLS-1$
						.name(p.getProperty(k + "name")) //$NON-NLS-1$
						.protocol(ServerProfile.Protocol.valueOf(p.getProperty(k + "protocol", "HTTP"))) //$NON-NLS-1$ //$NON-NLS-2$
						.host(p.getProperty(k + "host")) //$NON-NLS-1$
						.port(parseInt(p.getProperty(k + "port"), 0)) //$NON-NLS-1$
						.username(p.getProperty(k + "user", "")) //$NON-NLS-1$ //$NON-NLS-2$
						.connectTimeoutMillis(parseInt(p.getProperty(k + "connectTimeout"), //$NON-NLS-1$
								ServerProfile.DEFAULT_CONNECT_TIMEOUT_MILLIS))
						.readTimeoutMillis(parseInt(p.getProperty(k + "readTimeout"), //$NON-NLS-1$
								ServerProfile.DEFAULT_READ_TIMEOUT_MILLIS));
				String ex = p.getProperty(k + "excluded", ""); //$NON-NLS-1$ //$NON-NLS-2$
				List<String> pk = new ArrayList<>();
				for (String s : ex.split(SEP)) {
					if (!s.isBlank()) {
						pk.add(s.trim());
					}
				}
				ServerProfile built = b.excludedPackages(pk).build();
				if (ProfileValidator.hostError(built.host()) != null) {
					skipped++; // a tampered or hand-edited host must never reach the connector
					continue;
				}
				out.add(built);
			} catch (RuntimeException e) {
				skipped++; // skip a damaged entry
			}
		}
		return new Decoded(out, p.getProperty("lastSelected"), skipped); //$NON-NLS-1$
	}

	private static int parseInt(String s, int dflt) {
		try {
			return s == null ? dflt : Integer.parseInt(s.trim());
		} catch (NumberFormatException e) {
			return dflt;
		}
	}

	/** Splits user text (comma, semicolon or newline separated) into a package name list. */
	public static List<String> parsePackageList(String text) {
		List<String> l = new ArrayList<>();
		if (text != null) {
			for (String s : text.split("[,;\\r\\n]+")) { //$NON-NLS-1$
				if (!s.isBlank()) {
					l.add(s.trim());
				}
			}
		}
		return l;
	}

	public static String formatPackageList(java.util.Collection<String> names) {
		return String.join(", ", new ArrayList<>(names)); //$NON-NLS-1$
	}
}
