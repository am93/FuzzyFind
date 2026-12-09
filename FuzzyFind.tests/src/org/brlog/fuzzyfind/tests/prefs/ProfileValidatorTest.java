package org.brlog.fuzzyfind.tests.prefs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.brlog.fuzzyfind.model.ServerProfile.Protocol;
import org.brlog.fuzzyfind.prefs.ProfileValidator;
import org.brlog.fuzzyfind.prefs.ProfileValidator.Issue;
import org.brlog.fuzzyfind.prefs.ProfileValidator.Severity;
import org.junit.jupiter.api.Test;

class ProfileValidatorTest {

	private static List<Issue> v(String name, String host, String port, Protocol p, boolean cred) {
		return ProfileValidator.validate(name, host, port, p, cred, "10", "60");
	}

	@Test
	void validInputHasNoIssues() {
		assertTrue(v("n", "host.example.com", "5543", Protocol.HTTPS, true).isEmpty());
	}

	@Test
	void emptyHostAndNameAreErrors() {
		List<Issue> l = v(" ", "", "5543", Protocol.HTTPS, false);
		assertTrue(ProfileValidator.hasErrors(l));
		assertEquals(2, l.size());
	}

	@Test
	void hostWithSchemeOrCredentialsIsRejected() {
		assertTrue(ProfileValidator.hasErrors(v("n", "https://h", "1", Protocol.HTTPS, false)));
		assertTrue(ProfileValidator.hasErrors(v("n", "user@h", "1", Protocol.HTTPS, false)));
		assertTrue(ProfileValidator.hasErrors(v("n", "h/path", "1", Protocol.HTTPS, false)));
	}

	@Test
	void portRange() {
		for (String bad : new String[] { "0", "65536", "-1", "abc", "", null }) {
			assertTrue(ProfileValidator.hasErrors(v("n", "h", bad, Protocol.HTTP, false)), String.valueOf(bad));
		}
		assertFalse(ProfileValidator.hasErrors(v("n", "h", "1", Protocol.HTTP, false)));
		assertFalse(ProfileValidator.hasErrors(v("n", "h", "65535", Protocol.HTTP, false)));
	}

	@Test
	void httpWithCredentialsWarnsButDoesNotBlock() {
		List<Issue> l = v("n", "h", "5555", Protocol.HTTP, true);
		assertEquals(1, l.size());
		assertEquals(Severity.WARNING, l.get(0).severity);
		assertFalse(ProfileValidator.hasErrors(l));
		assertTrue(v("n", "h", "5555", Protocol.HTTP, false).isEmpty());
	}

	@Test
	void timeoutsMustBePositive() {
		assertTrue(ProfileValidator.hasErrors(ProfileValidator.validate("n", "h", "1", Protocol.HTTPS, false, "0", "60")));
		assertTrue(ProfileValidator.hasErrors(ProfileValidator.validate("n", "h", "1", Protocol.HTTPS, false, "10", "x")));
	}

	@Test
	void strictHostSyntaxAcceptsNamesAndLiterals() {
		for (String h : new String[] { "localhost", "is-1.corp.example.com", "10.0.0.5", "[::1]", "[2001:db8::1]",
				"[fe80::1:2:3:4]", "[::ffff:192.168.0.1]", " host.example.com " }) {
			assertEquals(null, ProfileValidator.hostError(h), h);
		}
	}

	@Test
	void strictHostSyntaxRejectsTricks() {
		for (String h : new String[] { "a.b:80", "host:5555", "a%40b", "a@b", "a b", "a\tb", "a\nb", "a\u0000b", "host\u007f",
				"ho_st", "-a.b", "a-.b", "a..b", ".a", "a.", "[::1", "::1]", "[::1]x", "[:::1]", "[1::2::3]", "[12345::1]",
				"[::1%eth0]", "[g::1]", "[1:2:3:4:5:6:7:8:9]", "[::300.1.1.1]", "h\u00f6st", "http://h", "h/x", "h\\x", "h?x",
				"h#x", "a".repeat(64) + ".com", "a.".repeat(130) + "com" }) {
			assertTrue(ProfileValidator.hostError(h) != null, "should be rejected: " + h);
		}
		assertTrue(ProfileValidator.hasErrors(v("n", "a.b:80", "1", Protocol.HTTPS, false)));
		assertTrue(ProfileValidator.hasErrors(v("n", "a%40b", "1", Protocol.HTTPS, false)));
		assertTrue(ProfileValidator.hasErrors(v("n", "h", "70000", Protocol.HTTPS, false)));
		assertTrue(ProfileValidator.hasErrors(v("n", "h", "5555", null, false)));
	}
}
