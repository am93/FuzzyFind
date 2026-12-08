package org.brlog.fuzzyfind.tests.index;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import org.brlog.fuzzyfind.index.FileIndexStore;
import org.brlog.fuzzyfind.index.IndexGeneration;
import org.brlog.fuzzyfind.index.IndexSnapshot;
import org.brlog.fuzzyfind.model.ArtifactId;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.ArtifactType;
import org.brlog.fuzzyfind.model.NodeTypeMapping;
import org.brlog.fuzzyfind.model.PackageInfo;
import org.brlog.fuzzyfind.model.PackageScanResult;
import org.brlog.fuzzyfind.model.ScanReport;
import org.brlog.fuzzyfind.model.ScanStatus;
import org.brlog.fuzzyfind.search.FuzzySearchEngine;
import org.brlog.fuzzyfind.search.SearchQuery;
import org.brlog.fuzzyfind.ui.model.FilterOptions;
import org.brlog.fuzzyfind.ui.model.ArtifactFormat;
import org.brlog.fuzzyfind.ui.model.StatusTextComposer;
import org.brlog.fuzzyfind.ui.model.TypeBreakdown;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TypeMappingIndexTest {
	private static final String P = "11111111-2222-3333-4444-555555555555";

	@TempDir
	Path root;

	private static ArtifactRecord rec(String name, ArtifactType type, String... extras) {
		ArtifactRecord.Builder b = ArtifactRecord.builder(new ArtifactId(P, "Pkg", "ns:" + name), name).namespace("ns")
				.type(type);
		for (int i = 0; i < extras.length; i += 2) {
			b.extra(extras[i], extras[i + 1]);
		}
		return b.build();
	}

	private IndexSnapshot roundTrip(List<ArtifactRecord> recs) throws IOException {
		FileIndexStore store = new FileIndexStore(root, P);
		try (IndexGeneration g = store.beginGeneration()) {
			g.addPackage(new PackageInfo("Pkg", "", true, null, null));
			g.addArtifacts(recs);
			g.commit(new ScanReport(P, ScanStatus.SUCCESS, Instant.parse("2024-01-01T00:00:00Z"),
					Instant.parse("2024-01-01T00:00:05Z"), List.of(new PackageScanResult("Pkg", ScanStatus.SUCCESS, recs.size(), 1, "")),
					List.of(), List.of()));
		}
		return new FileIndexStore(root, P).openCurrent().get(); // a fresh store = a restart
	}

	@Test
	void dynamicTypeAndDisplayNameSurviveARestart() throws Exception {
		ArtifactType dyn = NodeTypeMapping.dynamicType("foo", null, "bar", null);
		IndexSnapshot s = roundTrip(List.of(rec("a", dyn, "rawType", "foo", "rawSubType", "bar")));
		ArtifactRecord r = s.artifacts().get(new ArtifactId(P, "Pkg", "ns:a")).get();
		assertEquals(dyn, r.type());
		assertEquals("Foo (bar)", r.type().displayName());
		// type filter list comes from the index, no server call; a dynamic type selected before the restart still matches
		FilterOptions fo = FilterOptions.from(s.artifacts());
		assertEquals(List.of("Foo (bar)"), fo.types().stream().map(ArtifactType::displayName).toList());
		SearchQuery q = SearchQuery.builder().text("a").types(List.of(ArtifactType.of(dyn.id()))).build();
		assertEquals(1, new FuzzySearchEngine().search(q, List.of(s.artifacts()), org.brlog.fuzzyfind.connector.CancellationToken.NONE).items().size());
		assertTrue(ArtifactFormat.details(r, ZoneOffset.UTC).stream().anyMatch(kv -> kv[0].equals("rawType") && kv[1].equals("foo")));
	}

	@Test
	void oldIndexesAreReDerivedAtLoadTimeFromTheStoredRawValues() throws Exception {
		IndexSnapshot s = roundTrip(List.of(
				rec("notif", ArtifactType.UNKNOWN, "rawType", "AdapterRuntimeNotification"),
				rec("conn", ArtifactType.UNKNOWN, "rawType", "ConnectionData"),
				rec("flow", ArtifactType.UNKNOWN, "rawSubType", "flow"),
				rec("wsd", ArtifactType.SERVICE_OTHER, "rawType", "webServiceDescriptor"),
				rec("novel", ArtifactType.UNKNOWN, "rawType", "futureThing"),
				rec("bare", ArtifactType.UNKNOWN),
				rec("sched", ArtifactType.SCHEDULE, "rawType", "whatever")));
		assertEquals(ArtifactType.ADAPTER_NOTIFICATION, type(s, "notif"));
		assertEquals(ArtifactType.ADAPTER_CONNECTION, type(s, "conn"));
		assertEquals(ArtifactType.SERVICE_FLOW, type(s, "flow"));
		assertEquals(ArtifactType.WS_DESCRIPTOR, type(s, "wsd"));
		assertEquals("Future Thing", type(s, "novel").displayName());
		assertEquals(ArtifactType.UNKNOWN, type(s, "bare")); // nothing stored: only a rescan can help
		assertEquals(ArtifactType.SCHEDULE, type(s, "sched"));
	}

	private static ArtifactType type(IndexSnapshot s, String name) {
		return s.artifacts().get(new ArtifactId(P, "Pkg", "ns:" + name)).get().type();
	}

	@Test
	void typeBreakdownInTheScanReport() throws Exception {
		IndexSnapshot s = roundTrip(List.of(rec("a", ArtifactType.SERVICE_FLOW), rec("b", ArtifactType.SERVICE_FLOW),
				rec("c", NodeTypeMapping.dynamicType("foo", null, "bar", null)), rec("d", ArtifactType.UNKNOWN),
				rec("f", ArtifactType.FOLDER)));
		List<String> lines = TypeBreakdown.of(s.artifacts()).lines();
		assertEquals("Flow Service: 2", lines.get(0));
		assertTrue(lines.stream().anyMatch(l -> l.startsWith("Foo (bar): 1") && l.contains("unmapped")), lines.toString());
		assertTrue(lines.contains("Items: 4, folders (not items): 1"), lines.toString());
		assertTrue(lines.contains("Unmapped (dynamic) types: 1 covering 1 item(s)"), lines.toString());
		assertTrue(lines.stream().anyMatch(l -> l.startsWith("Unclassified") && l.endsWith(": 1 item(s)")), lines.toString());
		String rep = StatusTextComposer.fullReport(s.report().get(), ZoneOffset.UTC, s.artifacts());
		assertTrue(rep.contains("Type breakdown"), rep);
		assertTrue(rep.contains("Flow Service: 2"), rep);
	}
}
