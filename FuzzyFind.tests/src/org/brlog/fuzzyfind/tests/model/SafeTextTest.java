package org.brlog.fuzzyfind.tests.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.brlog.fuzzyfind.model.SafeText;
import org.junit.jupiter.api.Test;

class SafeTextTest {
	@Test
	void normalNamesAreUnchanged() {
		assertEquals("my.ns.sub:doSomething_1$x", SafeText.sanitizeName("my.ns.sub:doSomething_1$x"));
		assertEquals("pkg.\u00fcber:svc", SafeText.sanitizeName("pkg.\u00fcber:svc"));
		assertEquals("", SafeText.sanitizeName(null));
	}

	@Test
	void controlCharactersNewlinesAndEscapesAreStripped() {
		assertEquals("a:brm -rf /", SafeText.sanitizeName("a:b\nrm -rf /"));
		assertEquals("a:b[31mx", SafeText.sanitizeName("a:b\u001b[31mx"));
		assertEquals("ab", SafeText.sanitizeName("a\r\u0000\u007f\u0085\u2028\u2029b"));
		assertEquals("ab", SafeText.sanitizeName("a\u202Eb")); // bidi override
		assertEquals("ab", SafeText.sanitizeName("a\u200bb")); // zero width space
	}

	@Test
	void lengthIsCappedWithoutSplittingSurrogatePairs() {
		String s = SafeText.sanitizeName("x".repeat(5000));
		assertEquals(SafeText.MAX_NAME_LENGTH, s.length());
		String emoji = "\uD83D\uDE00";
		String t = SafeText.sanitizeName("x" + emoji.repeat(400));
		assertTrue(t.length() <= SafeText.MAX_NAME_LENGTH);
		assertTrue(Character.isLowSurrogate(t.charAt(t.length() - 1)));
	}
}
