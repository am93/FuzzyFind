package org.brlog.fuzzyfind.tests.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import org.brlog.fuzzyfind.connector.CancellationToken;
import org.brlog.fuzzyfind.index.ArtifactIndex;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.ArtifactType;
import org.brlog.fuzzyfind.search.FuzzySearchEngine;
import org.brlog.fuzzyfind.search.MatchField;
import org.brlog.fuzzyfind.search.MatchRange;
import org.brlog.fuzzyfind.search.ScoredArtifact;
import org.brlog.fuzzyfind.search.SearchFilter;
import org.brlog.fuzzyfind.search.SearchQuery;
import org.brlog.fuzzyfind.search.SearchResult;
import org.junit.jupiter.api.Test;

class FuzzySearchEngineTest {

	private final FuzzySearchEngine engine = new FuzzySearchEngine();

	private static final ArtifactRecord GET_CUST = SearchFixtures.rec("p1", "WmCustomer", "com.mycomp.customer",
			"getCustomerDetails", ArtifactType.SERVICE_FLOW, "Reads the customer master record");
	private static final ArtifactRecord VALIDATE = SearchFixtures.rec("p1", "WmOrders", "com.mycomp.orders",
			"validateOrder", ArtifactType.SERVICE_JAVA, "");
	private static final ArtifactRecord GET_ORDER = SearchFixtures.rec("p1", "WmOrders", "com.mycomp.orders",
			"getOrder", ArtifactType.SERVICE_FLOW, "");
	private static final ArtifactRecord INT_DASH = SearchFixtures.rec("p1", "WmIntegration", "int.tickets",
			"INT-2327", ArtifactType.SERVICE_FLOW, "");
	private static final ArtifactRecord INT_PLAIN = SearchFixtures.rec("p1", "WmIntegration", "int.tickets",
			"INT2327", ArtifactType.SERVICE_FLOW, "");
	private static final ArtifactRecord INT_OTHER = SearchFixtures.rec("p1", "WmIntegration", "int.tickets",
			"INT-9999", ArtifactType.SERVICE_FLOW, "");
	private static final ArtifactRecord ADAPTER_CONN = SearchFixtures.rec("p1", "WmSapAdapter", "sap.connections",
			"SapConnection", ArtifactType.ADAPTER_CONNECTION, "");
	private static final ArtifactRecord ADAPTER_PKG = SearchFixtures.rec("p1", "WmJDBCAdapter", "jdbc.util",
			"closeAll", ArtifactType.SERVICE_JAVA, "");
	private static final ArtifactRecord UNDER = SearchFixtures.rec("p1", "WmUtil", "util.text", "to_upper_case",
			ArtifactType.SERVICE_JAVA, "");
	private static final ArtifactRecord LONG_DESC = SearchFixtures.rec("p1", "WmMisc", "misc", "doIt",
			ArtifactType.SERVICE_FLOW, "Synchronizes warehouse inventory nightly");

	private ArtifactIndex base() {
		return SearchFixtures.index("p1", List.of(GET_CUST, VALIDATE, GET_ORDER, INT_DASH, INT_PLAIN, INT_OTHER,
				ADAPTER_CONN, ADAPTER_PKG, UNDER, LONG_DESC));
	}

	private SearchResult search(String text, ArtifactIndex... idx) {
		return engine.search(SearchQuery.of(text), List.of(idx.length == 0 ? new ArtifactIndex[] { base() } : idx),
				CancellationToken.NONE);
	}

	private static List<String> names(SearchResult r) {
		return r.items().stream().map(s -> s.record().name()).collect(Collectors.toList());
	}

	@Test
	void lowercasePrefixOfCamelCaseName() {
		SearchResult r = search("getcust");
		assertEquals("getCustomerDetails", r.items().get(0).record().name());
		assertEquals(List.of(new MatchRange(MatchField.NAME, 0, 7)), r.items().get(0).matchRanges());
		assertFalse(names(r).contains("validateOrder"));
	}

	@Test
	void subsequenceAcrossWords() {
		SearchResult r = search("custdet");
		assertEquals("getCustomerDetails", r.items().get(0).record().name());
		List<MatchRange> ranges = r.items().get(0).matchRanges();
		assertFalse(ranges.isEmpty());
		for (MatchRange m : ranges) {
			assertEquals(MatchField.NAME, m.field());
		}
		assertEquals(3, ranges.get(0).start());
	}

	@Test
	void wordsInAnyOrderWithoutSeparator() {
		assertEquals("validateOrder", search("ordval").items().get(0).record().name());
	}

	@Test
	void digitsAndSeparatorsAreNormalized() {
		SearchResult r = search("INT2327");
		assertTrue(names(r).containsAll(List.of("INT-2327", "INT2327")));
		assertFalse(names(r).contains("INT-9999"));
		SearchResult r2 = search("INT-2327");
		assertTrue(names(r2).containsAll(List.of("INT-2327", "INT2327")));
		// exact spelling first
		assertEquals("INT-2327", r2.items().get(0).record().name());
		assertEquals("INT2327", r.items().get(0).record().name());
		assertEquals(r.items().get(0).score() > r.items().get(1).score(), true);
	}

	@Test
	void separatorsUnderscoreDotHyphenAndCase() {
		assertEquals("to_upper_case", search("to-upper.case").items().get(0).record().name());
		assertEquals("to_upper_case", search("TOUPPERCASE").items().get(0).record().name());
		assertEquals("getCustomerDetails", search("GET_CUSTOMER").items().get(0).record().name());
		assertEquals("getCustomerDetails", search("customer details").items().get(0).record().name());
		assertEquals("getCustomerDetails", search("details customer").items().get(0).record().name());
		assertEquals("to_upper_case", search("upper case").items().get(0).record().name());
	}

	@Test
	void namespacePathMatchesQualifiedName() {
		SearchResult r = search("com.mycomp");
		assertEquals(3, r.items().size(), names(r).toString());
		for (ScoredArtifact s : r.items()) {
			assertTrue(s.record().namespace().startsWith("com.mycomp"));
			assertEquals(MatchField.QUALIFIED_NAME, s.matchRanges().get(0).field());
		}
		SearchResult r2 = search("com.mycomp.orders");
		assertEquals(2, r2.items().size());
		SearchResult r3 = search("mycomp orders getorder");
		assertEquals("getOrder", r3.items().get(0).record().name());
	}

	@Test
	void packageNameAndTypeMatchAtLowerWeight() {
		SearchResult r = search("adapter");
		List<String> n = names(r);
		assertTrue(n.contains("SapConnection"), n.toString()); // by type (Adapter connection)
		assertTrue(n.contains("closeAll"), n.toString()); // by package WmJDBCAdapter
		ScoredArtifact pkg = r.items().stream().filter(s -> s.record().name().equals("closeAll")).findFirst().get();
		assertEquals(MatchField.PACKAGE, pkg.matchRanges().get(0).field());
		assertEquals("WmJDBCAdapter".toLowerCase().indexOf("adapter"), pkg.matchRanges().get(0).start());
	}

	@Test
	void descriptionMatchIsLowest() {
		SearchResult r = search("warehouse");
		assertEquals(List.of("doIt"), names(r));
		MatchRange m = r.items().get(0).matchRanges().get(0);
		assertEquals(MatchField.DESCRIPTION, m.field());
		assertEquals("warehouse", r.items().get(0).record().description().substring(m.start(), m.end()));
		// name match beats description match
		ArtifactRecord nameHit = SearchFixtures.rec("P", "x", "warehouseSync");
		ArtifactIndex idx = SearchFixtures.index("p1", List.of(LONG_DESC, nameHit));
		assertEquals("warehouseSync", search("warehouse", idx).items().get(0).record().name());
	}

	@Test
	void typosMissingExtraAndTransposedCharacters() {
		for (String q : new String[] { "custmer", "custoomer", "cusotmer", "customre" }) {
			SearchResult r = search(q);
			assertTrue(names(r).contains("getCustomerDetails"), q + " -> " + names(r));
		}
		// two-word query with a typo in each word
		assertTrue(names(search("valdateOrdr")).contains("validateOrder"));
	}

	@Test
	void exactBeatsPrefixBeatsWordStartBeatsFuzzy() {
		List<ArtifactRecord> l = List.of(SearchFixtures.rec("P", "x", "order"), SearchFixtures.rec("P", "x", "orderLine"),
				SearchFixtures.rec("P", "x", "myOrder"), SearchFixtures.rec("P", "x", "oredr"),
				SearchFixtures.rec("P", "x", "overdueReminder"), SearchFixtures.rec("P", "x", "unrelated"));
		SearchResult r = search("order", SearchFixtures.index("p1", l));
		assertEquals(List.of("order", "orderLine", "myOrder", "overdueReminder", "oredr"), names(r));
		int[] scores = r.items().stream().mapToInt(ScoredArtifact::score).toArray();
		for (int i = 1; i < scores.length; i++) {
			assertTrue(scores[i - 1] >= scores[i]);
		}
		assertFalse(names(r).contains("unrelated"));
	}

	@Test
	void deterministicOrderOnEqualScores() {
		List<ArtifactRecord> l = new ArrayList<>();
		for (String pkg : new String[] { "PkgC", "PkgA", "PkgB" }) {
			l.add(SearchFixtures.rec(pkg, "ns", "Sync"));
		}
		l.add(SearchFixtures.rec("PkgA", "ns", "sync"));
		l.add(SearchFixtures.rec("PkgA", "ns", "syncZ"));
		SearchResult r1 = search("sync", SearchFixtures.index("p1", l));
		List<ArtifactRecord> shuffled = new ArrayList<>(l);
		java.util.Collections.reverse(shuffled);
		SearchResult r2 = search("sync", SearchFixtures.index("p1", shuffled));
		assertEquals(r1.items().stream().map(s -> s.record().id()).collect(Collectors.toList()),
				r2.items().stream().map(s -> s.record().id()).collect(Collectors.toList()));
		// the exact lowercase-equal names come first (case-insensitive name order, then qualified name), syncZ last
		assertEquals("syncZ", r1.items().get(r1.items().size() - 1).record().name());
	}

	@Test
	void filtersTypesPackagesNamespaceProfileAndCustom() {
		ArtifactIndex p2 = SearchFixtures.index("p2", List.of(SearchFixtures.rec("p2", "WmOrders", "com.mycomp.orders",
				"getOrder", ArtifactType.SERVICE_FLOW, "")));
		List<ArtifactIndex> both = List.of(base(), p2);
		SearchResult all = engine.search(SearchQuery.of("getorder"), both, CancellationToken.NONE);
		assertEquals(2, all.items().size());
		assertEquals(1, engine.search(SearchQuery.builder().text("getorder").profileId("p2").build(), both,
				CancellationToken.NONE).items().size());
		assertEquals(List.of("validateOrder"), names(engine.search(SearchQuery.builder().text("order")
				.types(List.of(ArtifactType.SERVICE_JAVA)).build(), List.of(base()), CancellationToken.NONE)));
		assertEquals(3, engine.search(SearchQuery.builder().packages(List.of("WmIntegration")).build(),
				List.of(base()), CancellationToken.NONE).items().size());
		assertEquals(3, engine.search(SearchQuery.builder().namespacePrefix("com.mycomp").build(), List.of(base()),
				CancellationToken.NONE).items().size());
		AtomicInteger calls = new AtomicInteger();
		SearchFilter custom = new SearchFilter() {
			@Override
			public String id() {
				return "custom";
			}

			@Override
			public boolean accepts(ArtifactRecord r) {
				calls.incrementAndGet();
				return r.name().startsWith("get");
			}
		};
		SearchResult r = engine.search(SearchQuery.builder().text("order").filter(custom).build(), List.of(base()),
				CancellationToken.NONE);
		assertEquals(List.of("getOrder"), names(r));
		assertTrue(calls.get() > 0);
	}

	@Test
	void filterOnlyQueryListsAllowedRecordsSortedByName() {
		SearchResult r = engine.search(SearchQuery.builder().namespacePrefix("com.mycomp.orders").build(),
				List.of(base()), CancellationToken.NONE);
		assertEquals(List.of("getOrder", "validateOrder"), names(r));
		assertTrue(r.items().get(0).matchRanges().isEmpty());
	}

	@Test
	void limitIsHonouredAndTotalCounted() {
		List<ArtifactRecord> l = new ArrayList<>();
		for (int i = 0; i < 1000; i++) {
			l.add(SearchFixtures.rec("P" + (i % 7), "ns.sub", "service" + i));
		}
		SearchResult r = engine.search(SearchQuery.builder().text("service").limit(25).build(),
				List.of(SearchFixtures.index("p1", l)), CancellationToken.NONE);
		assertEquals(25, r.items().size());
		assertEquals(1000, r.totalMatches());
		assertTrue(r.isTruncated());
		assertFalse(r.isCancelled());
	}

	@Test
	void noResults() {
		SearchResult r = search("qqqqzzzzxx");
		assertTrue(r.items().isEmpty());
		assertEquals(0, r.totalMatches());
		assertTrue(search("???").items().isEmpty());
	}

	@Test
	void cancellationReturnsPartialFlaggedResult() {
		List<ArtifactRecord> l = new ArrayList<>();
		for (int i = 0; i < 50_000; i++) {
			l.add(SearchFixtures.rec("P", "ns", "service" + i));
		}
		ArtifactIndex idx = SearchFixtures.index("p1", l);
		SearchResult none = engine.search(SearchQuery.of("service"), List.of(idx), () -> true);
		assertTrue(none.isCancelled());
		assertTrue(none.items().isEmpty());
		AtomicInteger polls = new AtomicInteger();
		SearchResult partial = engine.search(SearchQuery.builder().text("service").limit(5000).build(), List.of(idx),
				() -> polls.incrementAndGet() > 3);
		assertTrue(partial.isCancelled());
		assertTrue(partial.items().size() > 0 && partial.items().size() < 50_000, "" + partial.items().size());
	}

	@Test
	void highlightRangesPointAtMatchedText() {
		SearchResult r = search("customer details");
		ScoredArtifact s = r.items().get(0);
		assertEquals(1, s.matchRanges().size());
		MatchRange only = s.matchRanges().get(0);
		assertEquals(MatchField.NAME, only.field());
		assertEquals("CustomerDetails", s.record().displayName().substring(only.start(), only.end()));
		SearchResult r2 = search("INT2327");
		ScoredArtifact exactish = r2.items().get(0);
		assertEquals(List.of(new MatchRange(MatchField.NAME, 0, 7)), exactish.matchRanges());
		ScoredArtifact dash = r2.items().stream().filter(x -> x.record().name().equals("INT-2327")).findFirst().get();
		assertEquals(List.of(new MatchRange(MatchField.NAME, 0, 3), new MatchRange(MatchField.NAME, 4, 8)),
				dash.matchRanges());
		for (ScoredArtifact x : r.items()) {
			for (MatchRange m : x.matchRanges()) {
				assertTrue(m.end() <= textOf(x, m.field()).length());
			}
		}
	}

	private static String textOf(ScoredArtifact s, MatchField f) {
		switch (f) {
		case NAME:
			return s.record().displayName();
		case QUALIFIED_NAME:
			return s.record().id().qualifiedName();
		case PACKAGE:
			return s.record().id().packageName();
		default:
			return s.record().description();
		}
	}

	@Test
	void indexOnlyNoServerNeeded() {
		// the engine only needs ArtifactIndex views: searching works with no connector involved at all
		assertEquals(1, search("getcust").items().size());
	}

	@Test
	void searchDataIsCachedPerIndexAndSafeConcurrently() throws Exception {
		ArtifactIndex idx = base();
		engine.prepare(idx);
		List<Thread> ts = new ArrayList<>();
		AtomicInteger failures = new AtomicInteger();
		for (int t = 0; t < 4; t++) {
			Thread th = new Thread(() -> {
				for (int i = 0; i < 200; i++) {
					if (!names(search("custdet", idx)).contains("getCustomerDetails")) {
						failures.incrementAndGet();
					}
				}
			});
			ts.add(th);
			th.start();
		}
		for (Thread th : ts) {
			th.join();
		}
		assertEquals(0, failures.get());
	}
}
