package org.brlog.fuzzyfind.tests.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.brlog.fuzzyfind.connector.CancellationToken;
import org.brlog.fuzzyfind.exclusion.ExclusionEntry;
import org.brlog.fuzzyfind.exclusion.PackageExclusions;
import org.brlog.fuzzyfind.index.ArtifactIndex;
import org.brlog.fuzzyfind.prefs.GeneralSettings;
import org.brlog.fuzzyfind.search.FuzzySearchEngine;
import org.brlog.fuzzyfind.search.SearchQuery;
import org.brlog.fuzzyfind.search.SearchResult;
import org.brlog.fuzzyfind.tests.search.SearchFixtures;
import org.brlog.fuzzyfind.ui.model.FilterOptions;
import org.brlog.fuzzyfind.ui.model.ItemFilter;
import org.brlog.fuzzyfind.ui.model.PackageExclusionFilter;
import org.junit.jupiter.api.Test;

/** The view hides excluded packages at once: search results, Package dropdown values and the "Indexed: N items" count. */
class ExclusionViewFilterTest {
	private static ArtifactIndex index() {
		return SearchFixtures.index("p1", List.of(SearchFixtures.rec("PkgA", "a", "orderCreate"),
				SearchFixtures.rec("PkgA", "a", "orderCancel"), SearchFixtures.rec("WmRoot", "w", "orderAdmin"),
				SearchFixtures.rec("MyTest", "t", "orderMock"), SearchFixtures.rec("MyTest", "t", "orderStub")));
	}

	private static PackageExclusions ex(String... p) {
		return PackageExclusions.of(java.util.Arrays.stream(p).map(ExclusionEntry::enabled).toList(), Set.of());
	}

	@Test
	void countAndPackageDropdownIgnoreExcludedPackages() {
		FilterOptions all = FilterOptions.from(index());
		assertEquals(5, all.itemCount());
		assertEquals(3, all.packages().size());
		FilterOptions fo = FilterOptions.from(index(), ex("Wm.*", ".*Test"));
		assertEquals(2, fo.itemCount());
		assertEquals(List.of("PkgA"), fo.packages());
		assertEquals(List.of("a"), fo.namespaces()); // namespaces of hidden items are not offered either
		assertEquals(5, FilterOptions.from(index(), PackageExclusions.none()).itemCount());
	}

	@Test
	void searchResultsHideExcludedPackagesWithoutARescan() {
		FuzzySearchEngine engine = new FuzzySearchEngine();
		SearchQuery plain = SearchQuery.builder().text("order").limit(50).filter(ItemFilter.excludeFolders()).build();
		SearchResult before = engine.search(plain, List.of(index()), CancellationToken.NONE);
		assertEquals(5, before.items().size());
		SearchQuery q = SearchQuery.builder().text("order").limit(50).filter(ItemFilter.excludeFolders())
				.filter(new PackageExclusionFilter(ex("Wm.*", ".*Test"))).build();
		SearchResult after = engine.search(q, List.of(index()), CancellationToken.NONE);
		assertEquals(2, after.items().size());
		assertTrue(after.items().stream().allMatch(s -> s.record().id().packageName().equals("PkgA")));
		// changing the rules changes the view at once
		SearchQuery q2 = SearchQuery.builder().text("order").limit(50)
				.filter(new PackageExclusionFilter(ex("PkgA"))).build();
		assertEquals(3, engine.search(q2, List.of(index()), CancellationToken.NONE).items().size());
	}

	@Test
	void filterDecisionsFollowTheRules() {
		PackageExclusionFilter f = new PackageExclusionFilter(ex("Wm.*"));
		assertFalse(f.accepts(SearchFixtures.rec("WmRoot", "w", "x")));
		assertTrue(f.accepts(SearchFixtures.rec("PkgA", "w", "x")));
		assertEquals("excludedPackages", f.id());
	}

	@Test
	void exclusionPreferenceChangeRefreshesTheOpenView() {
		assertTrue(GeneralSettings.affectsView(GeneralSettings.EXCLUDED_PACKAGE_PATTERNS));
	}
}
