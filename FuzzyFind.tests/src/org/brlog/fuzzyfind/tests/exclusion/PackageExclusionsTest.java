package org.brlog.fuzzyfind.tests.exclusion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.brlog.fuzzyfind.exclusion.BudgetedCharSequence;
import org.brlog.fuzzyfind.exclusion.ExclusionEntry;
import org.brlog.fuzzyfind.exclusion.MatchBudgetExceededException;
import org.brlog.fuzzyfind.exclusion.PackageExclusions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class PackageExclusionsTest {
	private static PackageExclusions of(String... patterns) {
		return PackageExclusions.of(java.util.Arrays.stream(patterns).map(ExclusionEntry::enabled).toList(), Set.of());
	}

	@Test
	void patternMustMatchTheWholeNameNotAPart() {
		PackageExclusions ex = of("Wm.*", ".*Test");
		assertTrue(ex.isExcluded("WmRoot"));
		assertTrue(ex.isExcluded("Wm"));
		assertTrue(ex.isExcluded("MyTest"));
		assertFalse(ex.isExcluded("AWmRoot")); // "Wm.*" does not match from the middle
		assertFalse(ex.isExcluded("TestSuite")); // ".*Test" must reach the end
		assertFalse(of("Test").isExcluded("MyTest"));
		assertTrue(of("Test").isExcluded("Test"));
	}

	@Test
	void matchingIsCaseSensitiveUnlessTheInlineFlagIsUsed() {
		assertFalse(of("Wm.*").isExcluded("wmroot"));
		assertTrue(of("(?i)Wm.*").isExcluded("wmroot"));
		assertTrue(of("(?i)^zz.*").isExcluded("ZZ_Old"));
		assertTrue(of("(?i)^zz.*").isExcluded("zzOld"));
		assertFalse(of("^zz.*").isExcluded("ZZ_Old"));
	}

	@Test
	void anyOfSeveralEntriesExcludesAndDisabledEntriesAreIgnored() {
		PackageExclusions ex = PackageExclusions.of(List.of(ExclusionEntry.enabled("A.*"),
				new ExclusionEntry("B.*", false), ExclusionEntry.enabled("C.*")), Set.of());
		assertTrue(ex.isExcluded("Apple"));
		assertTrue(ex.isExcluded("Cherry"));
		assertFalse(ex.isExcluded("Banana"));
		assertEquals(List.of("A.*"), ex.matchingEntries("Apple").stream().map(ExclusionEntry::pattern).toList());
		PackageExclusions two = of("Ap.*", ".*le");
		assertEquals(2, two.matchingEntries("Apple").size());
		assertEquals("excluded by pattern Ap.*", two.reason("Apple").get());
		assertTrue(two.reason("Pear").isEmpty());
	}

	@Test
	void explicitProfileNamesAndRegexesAreCombinedWithOr() {
		PackageExclusions ex = PackageExclusions.of(List.of(ExclusionEntry.enabled("Wm.*")), Set.of("Default"));
		assertTrue(ex.isExcluded("Default"));
		assertTrue(ex.isExcluded("WmRoot"));
		assertFalse(ex.isExcluded("default")); // exact, case-sensitive like before
		assertEquals("excluded by profile", ex.reason("Default").get());
		assertTrue(ex.isExplicitlyExcluded("Default"));
		assertFalse(PackageExclusions.none().hasRules());
		assertFalse(PackageExclusions.none().isExcluded("x"));
	}

	@Test
	void invalidStoredEntryIsSkippedWithAWarningNotAnException() {
		PackageExclusions ex = of("(unclosed", "Wm.*", "a\nb");
		assertTrue(ex.isExcluded("WmRoot")); // the good entry still works
		assertFalse(ex.isExcluded("(unclosed"));
		List<String> w = ex.warnings();
		assertEquals(2, w.size(), w.toString());
		assertTrue(w.get(0).contains("(unclosed") && w.get(0).contains("ignored"), w.get(0));
	}

	@Test
	void catastrophicPatternIsAbortedTreatedAsNoMatchAndReported() {
		String evil = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaX";
		PackageExclusions ex = of("((a+)+)+$", "Wm.*"); // JDK 17 optimizes plain (a+)+$; the doubly nested form still explodes
		long t0 = System.nanoTime();
		assertFalse(ex.isExcluded(evil));
		long ms = (System.nanoTime() - t0) / 1_000_000;
		assertTrue(ms < 2000, "guard must abort quickly, took " + ms + " ms");
		assertEquals(1, ex.warnings().size(), ex.warnings().toString());
		assertTrue(ex.warnings().get(0).contains("((a+)+)+$") && ex.warnings().get(0).contains("took too long"));
		// the other entry is unaffected and the dead pattern is not retried (no second 50 ms burn, no second warning)
		assertTrue(ex.isExcluded("WmRoot"));
		assertFalse(ex.isExcluded(evil + "Y"));
		assertEquals(1, ex.warnings().size());
	}

	@Test
	void plainClassicPatternIsAlsoSafeWhateverTheJdkDoes() {
		PackageExclusions ex = of("(a+)+$");
		assertFalse(ex.isExcluded("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaX"));
		assertTrue(ex.isExcluded("aaaa")); // still a normal whole-name match when it is cheap
	}

	@Test
	@Timeout(5)
	void budgetedSequenceStopsAfterTheStepBudgetAndRawPatternWouldNot() {
		BudgetedCharSequence s = new BudgetedCharSequence("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaX", 1000,
				10_000_000_000L);
		assertThrows(MatchBudgetExceededException.class,
				() -> java.util.regex.Pattern.compile("(a+)+$").matcher(s).matches());
		// a harmless match stays within the budget
		assertTrue(java.util.regex.Pattern.compile("Wm.*").matcher(new BudgetedCharSequence("WmRoot")).matches());
	}

	@Test
	void budgetedSequenceStopsAfterTheTimeBudget() {
		BudgetedCharSequence s = new BudgetedCharSequence("x", Long.MAX_VALUE, 1_000_000L); // 1 ms
		assertThrows(MatchBudgetExceededException.class, () -> {
			long end = System.nanoTime() + 2_000_000_000L;
			while (System.nanoTime() < end) {
				s.charAt(0);
			}
		});
	}

	@Test
	void manyNamesAreMemoizedAndConsistent() {
		PackageExclusions ex = of("Pkg[0-4].*");
		for (int round = 0; round < 2; round++) {
			int n = 0;
			for (int i = 0; i < 10; i++) {
				if (ex.isExcluded("Pkg" + i + "X")) {
					n++;
				}
			}
			assertEquals(5, n);
		}
		assertEquals(5, ex.countExcluded(List.of("Pkg0", "Pkg1", "Pkg2", "Pkg3", "Pkg4", "Pkg5")));
	}

	@Test
	void cumulativeTimeBudgetSwitchesRegexRulesOffAndWarnsOnce() {
		PackageExclusions ex = PackageExclusions.withTotalBudget(List.of(ExclusionEntry.enabled("Wm.*")), Set.of(), 1L);
		assertTrue(ex.isExcluded("WmRoot")); // the first match is always evaluated and spends more than 1 ns
		assertFalse(ex.isExcluded("WmOther")); // budget spent: regex rules no longer match
		assertFalse(ex.isExcluded("WmThird"));
		assertEquals(1, ex.warnings().size(), ex.warnings().toString());
		assertTrue(ex.warnings().get(0).contains("total time budget"), ex.warnings().get(0));
	}

	@Test
	void explicitProfileNamesAreStillExcludedAfterTheBudgetIsSpent() {
		PackageExclusions ex = PackageExclusions.withTotalBudget(List.of(ExclusionEntry.enabled("Wm.*")), Set.of("Keep"), 1L);
		ex.isExcluded("WmRoot");
		assertTrue(ex.isExcluded("Keep"));
	}

	@Test
	void generousBudgetDoesNotChangeNormalMatching() {
		PackageExclusions ex = of("Wm.*");
		for (int i = 0; i < 2000; i++) {
			assertTrue(ex.isExcluded("Wm" + i));
		}
		assertTrue(ex.warnings().isEmpty());
	}
}
