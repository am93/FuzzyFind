package org.brlog.fuzzyfind.tests.search;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import org.brlog.fuzzyfind.connector.CancellationToken;
import org.brlog.fuzzyfind.index.ArtifactIndex;
import org.brlog.fuzzyfind.model.ArtifactId;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.ArtifactType;
import org.brlog.fuzzyfind.search.FuzzySearchEngine;
import org.brlog.fuzzyfind.search.SearchQuery;
import org.brlog.fuzzyfind.search.SearchResult;
import org.junit.jupiter.api.Test;

/** Micro benchmark style check with a generous threshold; the numbers printed are from the machine running it. */
class SearchPerformanceTest {

	private static final String[] WORDS = { "get", "set", "customer", "order", "validate", "details", "invoice", "item",
			"price", "update", "create", "delete", "sync", "map", "convert", "payment", "ship", "address", "account",
			"product", "stock", "report", "audit", "send", "receive", "parse", "build", "check", "load", "store" };
	private static final String[] AREAS = { "com.mycomp", "org.acme", "int.core", "utils", "sap.adapter", "jdbc.adapter" };

	@Test
	void queriesOverHalfAMillionRecordsStayFast() {
		int n = 500_000;
		Random rnd = new Random(42);
		List<ArtifactRecord> recs = new ArrayList<>(n);
		ArtifactType[] types = { ArtifactType.SERVICE_FLOW, ArtifactType.SERVICE_JAVA, ArtifactType.DOCUMENT_TYPE,
				ArtifactType.ADAPTER_CONNECTION, ArtifactType.TRIGGER };
		for (int i = 0; i < n; i++) {
			StringBuilder name = new StringBuilder();
			int parts = 2 + rnd.nextInt(3);
			for (int p = 0; p < parts; p++) {
				String w = WORDS[rnd.nextInt(WORDS.length)];
				name.append(p == 0 ? w : Character.toUpperCase(w.charAt(0)) + w.substring(1));
			}
			if (i % 5000 == 0) {
				name.append(i % 10000 == 0 ? "INT-2327" : "INT2327");
			}
			name.append(i);
			String ns = AREAS[rnd.nextInt(AREAS.length)] + ".area" + rnd.nextInt(40);
			String pkg = "Pkg" + rnd.nextInt(300);
			recs.add(ArtifactRecord.builder(new ArtifactId("p1", pkg, ns + ":" + name), name.toString()).namespace(ns)
					.type(types[rnd.nextInt(types.length)]).description(i % 7 == 0 ? "Handles " + WORDS[rnd.nextInt(WORDS.length)] : "")
					.build());
		}
		ArtifactIndex index = SearchFixtures.index("p1", recs);
		FuzzySearchEngine engine = new FuzzySearchEngine();
		long b0 = System.nanoTime();
		engine.prepare(index);
		long buildMs = (System.nanoTime() - b0) / 1_000_000;
		String[] queries = { "getcust", "custdet", "ordval", "INT2327", "adapter", "com.mycomp", "get customer",
				"custmer", "valdateOrdr", "a", "zzzzqq", "paymentship", "inv", "com.mycomp.area7 sync" };
		List<Long> samples = new ArrayList<>();
		StringBuilder log = new StringBuilder();
		for (int round = 0; round < 6; round++) {
			for (String q : queries) {
				long t0 = System.nanoTime();
				SearchResult r = engine.search(SearchQuery.of(q), List.of(index), CancellationToken.NONE);
				long ms = (System.nanoTime() - t0) / 1_000_000;
				if (round > 0) {
					samples.add(ms);
				}
				if (round == 5) {
					log.append(String.format("%n    %-22s %4d ms  total=%d shown=%d", q, ms, r.totalMatches(), r.items().size()));
				}
			}
		}
		long[] a = samples.stream().mapToLong(Long::longValue).sorted().toArray();
		long p50 = a[a.length / 2];
		long p95 = a[(int) Math.min(a.length - 1, Math.ceil(a.length * 0.95))];
		System.out.println("[perf] search over " + n + " records: first-use data build " + buildMs + " ms, warm p50 " + p50
				+ " ms, p95 " + p95 + " ms, max " + a[a.length - 1] + " ms (this machine only)" + log);
		assertTrue(p95 < 1000, "p95 " + p95 + " ms");
		assertTrue(Arrays.stream(a).max().getAsLong() < 3000);
	}
}
