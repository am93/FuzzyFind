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
}
