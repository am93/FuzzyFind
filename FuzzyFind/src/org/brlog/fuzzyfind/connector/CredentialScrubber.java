package org.brlog.fuzzyfind.connector;

import java.util.regex.Pattern;

/**
 * Removes credential-looking fragments from text before it is stored, shown or logged. Best effort and
 * defense-in-depth: code must still never put secrets into messages in the first place.
 */
public final class CredentialScrubber {
	/** Replacement for removed secrets. */
	public static final String MASK = "***";

	private static final Pattern URL_USERINFO = Pattern.compile("(?i)([a-z][a-z0-9+.-]*://)[^/\\s:@]*:[^/\\s@]*@");
	private static final Pattern AUTH_HEADER = Pattern
			.compile("(?i)(authorization|proxy-authorization|cookie|set-cookie)\\s*[:=]\\s*[^\\r\\n]*");
	private static final Pattern BASIC_TOKEN = Pattern.compile("(?i)\\b(basic|bearer)\\s+[a-z0-9+/=._~-]{6,}");
	private static final Pattern KEY_VALUE = Pattern
			.compile("(?i)\\b(pass(?:word|wd)?|pwd|secret|token|api[-_]?key)\\b(\\s*[=:]\\s*|\":\\s*\")[^\\s&;,\"']+");

	private CredentialScrubber() {
	}

	/** @return the text with credentials masked; null stays null */
	public static String scrub(String text) {
		if (text == null || text.isEmpty()) {
			return text;
		}
		String s = URL_USERINFO.matcher(text).replaceAll("$1" + MASK + "@");
		s = AUTH_HEADER.matcher(s).replaceAll("$1: " + MASK);
		s = BASIC_TOKEN.matcher(s).replaceAll("$1 " + MASK);
		s = KEY_VALUE.matcher(s).replaceAll("$1$2" + MASK);
		return s;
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
