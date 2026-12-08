package org.brlog.fuzzyfind.tests.exclusion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.brlog.fuzzyfind.exclusion.ExclusionEntry;
import org.brlog.fuzzyfind.exclusion.ExclusionPatternCodec;
import org.brlog.fuzzyfind.exclusion.ExclusionValidator;
import org.junit.jupiter.api.Test;

class ExclusionPatternCodecTest {
	private static List<ExclusionEntry> roundTrip(List<ExclusionEntry> in) {
		ExclusionPatternCodec.Decoded d = ExclusionPatternCodec.decode(ExclusionPatternCodec.encode(in));
		assertTrue(d.warnings().isEmpty(), d.warnings().toString());
		return d.entries();
	}

	@Test
	void emptyListIsTheEmptyString() {
		assertEquals("", ExclusionPatternCodec.encode(List.of()));
		assertTrue(ExclusionPatternCodec.decode("").entries().isEmpty());
		assertTrue(ExclusionPatternCodec.decode(null).entries().isEmpty());
		assertTrue(ExclusionPatternCodec.decode("   ").warnings().isEmpty());
	}

	@Test
	void orderAndEnabledFlagsArePreserved() {
		List<ExclusionEntry> in = List.of(ExclusionEntry.enabled("Wm.*"), new ExclusionEntry(".*Test", false),
				ExclusionEntry.enabled("(?i)^zz.*"));
		assertEquals(in, roundTrip(in));
		assertTrue(ExclusionPatternCodec.encode(in).startsWith("v1;+Wm.*;-.*Test;"));
	}

	@Test
	void trickyCharactersRoundTrip() {
		List<ExclusionEntry> in = List.of(ExclusionEntry.enabled("a|b"), ExclusionEntry.enabled("a;b;;c"),
				ExclusionEntry.enabled("back\\slash\\"), ExclusionEntry.enabled("\\;\\\\;\\n"),
				ExclusionEntry.enabled("line\nbreak\r\nand;\\n literal"), ExclusionEntry.enabled("v1;+x"),
				ExclusionEntry.enabled("+plus"), ExclusionEntry.enabled("-minus"), ExclusionEntry.enabled("ünï☃"),
				ExclusionEntry.enabled(";"), ExclusionEntry.enabled("\\"));
		assertEquals(in, roundTrip(in));
	}

	@Test
	void everythingIsOnOneLineSoItSurvivesAPreferencesFile() {
		String s = ExclusionPatternCodec.encode(List.of(ExclusionEntry.enabled("a\nb"), ExclusionEntry.enabled("c\rd")));
		assertFalse(s.contains("\n") || s.contains("\r"), s);
	}

	@Test
	void unknownVersionIsIgnoredWithAWarningNotAnException() {
		ExclusionPatternCodec.Decoded d = ExclusionPatternCodec.decode("v2;+Wm.*");
		assertTrue(d.entries().isEmpty());
		assertEquals(1, d.warnings().size());
		assertEquals(1, ExclusionPatternCodec.decode("Wm.*").warnings().size());
		assertEquals(1, ExclusionPatternCodec.decode("v1x").warnings().size());
	}

	@Test
	void damagedEntriesAreSkippedAndTheRestSurvives() {
		ExclusionPatternCodec.Decoded d = ExclusionPatternCodec.decode("v1;+ok;;?bad;+;-also");
		assertEquals(List.of(ExclusionEntry.enabled("ok"), new ExclusionEntry("also", false)), d.entries());
		assertEquals(3, d.warnings().size());
	}

	@Test
	void validatorRejectsBlankInvalidAndMultilinePatterns() {
		assertTrue(ExclusionValidator.validate("").isPresent());
		assertTrue(ExclusionValidator.validate("   ").isPresent());
		assertTrue(ExclusionValidator.validate(null).isPresent());
		String err = ExclusionValidator.validate("(unclosed").get();
		assertTrue(err.startsWith("Invalid regular expression"), err);
		assertFalse(err.contains("\n"), err); // inline: a single line
		assertTrue(ExclusionValidator.validate("a\nb").isPresent());
		assertTrue(ExclusionValidator.validate("a\rb").isPresent());
		assertTrue(ExclusionValidator.validate("x".repeat(ExclusionValidator.MAX_LENGTH + 1)).isPresent());
		for (String ok : new String[] { "Wm.*", ".*Test", "(?i)^zz.*", "a|b", "a\\nb", "[A-Z]{2}\\d+" }) {
			assertTrue(ExclusionValidator.validate(ok).isEmpty(), ok);
		}
	}
}
