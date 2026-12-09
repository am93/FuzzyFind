package org.brlog.fuzzyfind.connector;

import java.util.regex.Pattern;

/**
 * Removes credential-looking fragments from text before it is stored, shown or logged. Best effort and
 * defense-in-depth: code must still never put secrets into messages in the first place.
 */
public final class CredentialScrubber {
	/** Replacement for removed secrets. */
	public static final String MASK = "***";

	/** {@code scheme://user[:pass]@}: the whole userinfo part is masked (a bare user name is an identity leak too). */
	private static final Pattern URL_USERINFO = Pattern.compile("(?i)([a-z][a-z0-9+.-]*://)[^/\\s@]+@");
	/** JDBC and similar connection URLs: everything up to the next separator, they name hosts, databases and users. */
	private static final Pattern JDBC_URL = Pattern.compile("(?i)\\bjdbc:[^\\s\"'<>]+");
	private static final Pattern AUTH_HEADER = Pattern
			.compile("(?i)(authorization|proxy-authorization|cookie|set-cookie)\\s*[:=]\\s*[^\\r\\n]*");
	private static final Pattern BASIC_TOKEN = Pattern.compile("(?i)\\b(basic|bearer)\\s+[a-z0-9+/=._~-]{6,}");
	/** Key names (as a whole word, may be prefixed/suffixed: dbPassword, client_secret, connection.user). */
	private static final String SENSITIVE_WORDS = "pass(?:word|wd|phrase|code)|(?<![a-z])pass(?![a-z])|(?-i:Pass(?![a-z]))"
			+ "|pwd|secret|token|api[-_]?key|private[-_]?key|secret[-_]?key|access[-_]?key|credentials?|authorization"
			+ "|(?<![a-z])user(?:[-_]?(?:name|id))?(?![a-z])|(?-i:User(?:Name|Id)?(?![a-z]))|login|principal|dsn"
			+ "|connection[-_]?(?:string|url)";
	private static final Pattern KEY_VALUE = Pattern.compile("(?i)(\\b[\\w.-]{0,40}(?:" + SENSITIVE_WORDS
			+ ")[\\w.-]{0,40})(\"?\\s*[=:]\\s*)(?:\"[^\"\\r\\n]*\"|'[^'\\r\\n]*'|[^\\s&;,\"']+)");
	private static final java.util.Set<String> SENSITIVE_KEY_WORDS = java.util.Set.of("user", "username", "usr", "uid",
			"login", "principal", "dsn", "auth", "url", "uri", "host", "hostname", "server", "jdbc", "jndi", "pwd", "pass",
			"passwd", "password", "secret", "token", "credential", "credentials", "apikey");
	private static final String[] SENSITIVE_KEY_PARTS = { "password", "passwd", "passphrase", "secret", "token",
			"apikey", "credential", "privatekey", "accesskey", "authorization", "jdbc", "username", "connectionstring",
			"connectionurl" };
	private static final Pattern IPV4 = Pattern.compile("\\b(?:\\d{1,3}\\.){3}\\d{1,3}\\b");
	private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+");

	private CredentialScrubber() {
	}

	/** @return the text with credentials masked; null stays null */
	public static String scrub(String text) {
		if (text == null || text.isEmpty()) {
			return text;
		}
		String s = URL_USERINFO.matcher(text).replaceAll("$1" + MASK + "@");
		s = JDBC_URL.matcher(s).replaceAll("jdbc:" + MASK);
		s = AUTH_HEADER.matcher(s).replaceAll("$1: " + MASK);
		s = BASIC_TOKEN.matcher(s).replaceAll("$1 " + MASK);
		s = KEY_VALUE.matcher(s).replaceAll("$1$2" + MASK);
		return s;
	}

	/**
	 * True if an attribute / property NAME looks like it carries a secret, an identity, an address or a connection
	 * string (password, secret, token, key, credential, auth, user, login, jdbc, url, host, server ...). Values of such
	 * attributes must not be stored or reported.
	 */
	public static boolean isSensitiveKey(String key) {
		if (key == null || key.isEmpty()) {
			return false;
		}
		// split camelCase and separators into words so "dbPass" or "connection.user" are caught but "keyboard" is not
		String spaced = key.replaceAll("([a-z0-9])([A-Z])", "$1 $2").replaceAll("[^A-Za-z0-9]+", " ").trim();
		for (String w : spaced.toLowerCase(java.util.Locale.ROOT).split(" ")) {
			if (SENSITIVE_KEY_WORDS.contains(w)) {
				return true;
			}
		}
		String compact = spaced.replace(" ", "").toLowerCase(java.util.Locale.ROOT);
		for (String part : SENSITIVE_KEY_PARTS) {
			if (compact.contains(part)) {
				return true;
			}
		}
		return compact.endsWith("pwd");
	}

	/**
	 * Stronger variant for response samples that leave the machine in a support request: {@link #scrub(String)} plus
	 * IPv4 addresses and e-mail addresses.
	 */
	public static String scrubSample(String text) {
		String s = scrub(text);
		if (s == null || s.isEmpty()) {
			return s;
		}
		s = EMAIL.matcher(s).replaceAll("<email>");
		return IPV4.matcher(s).replaceAll("<ip>");
	}

	/** Like {@link #scrub(String)} and additionally masks every occurrence of the given literal secrets. */
	public static String scrub(String text, String... literalSecrets) {
		String s = scrub(text);
		if (s == null || literalSecrets == null) {
			return s;
		}
		for (String secret : literalSecrets) {
			if (secret != null && secret.length() >= 3) {
				s = s.replace(secret, MASK);
			}
		}
		return s;
	}
}
