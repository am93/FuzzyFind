package org.brlog.fuzzyfind.tests.ui;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.brlog.fuzzyfind.index.ArtifactIndex;
import org.brlog.fuzzyfind.model.ArtifactId;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.ArtifactType;
import org.brlog.fuzzyfind.model.PackageInfo;
import org.brlog.fuzzyfind.model.PackageScanResult;
import org.brlog.fuzzyfind.model.ScanReport;
import org.brlog.fuzzyfind.model.ScanStatus;
import org.brlog.fuzzyfind.scan.ScanProgress;
import org.brlog.fuzzyfind.search.MatchField;
import org.brlog.fuzzyfind.search.MatchRange;
import org.brlog.fuzzyfind.search.ScoredArtifact;
import org.brlog.fuzzyfind.ui.model.ArtifactFormat;
import org.brlog.fuzzyfind.ui.model.FilterOptions;
import org.brlog.fuzzyfind.ui.model.HighlightRanges;
import org.brlog.fuzzyfind.ui.model.IconKeys;
import org.brlog.fuzzyfind.ui.model.ItemFilter;
import org.brlog.fuzzyfind.ui.model.ResultColumn;
import org.brlog.fuzzyfind.ui.model.ResultOrdering;
import org.brlog.fuzzyfind.ui.model.StatusTextComposer;
import org.brlog.fuzzyfind.ui.model.StatusTextComposer.Connection;
import org.junit.jupiter.api.Test;

class ViewModelTest {

	private static ArtifactRecord rec(String pkg, String qn, ArtifactType t, String desc) {
		int c = qn.indexOf(':');
		return ArtifactRecord.builder(new ArtifactId("p", pkg, qn), c < 0 ? qn : qn.substring(c + 1))
				.namespace(c < 0 ? "" : qn.substring(0, c)).type(t).description(desc).build();
	}

	private static ScoredArtifact sa(ArtifactRecord r, int score, MatchRange... ranges) {
		return new ScoredArtifact(r, score, List.of(ranges));
	}

	private static final Instant T = Instant.parse("2024-05-06T07:08:09Z");

	private static ScanReport report(ScanStatus st, List<PackageScanResult> pr, List<String> errors) {
		return new ScanReport("p", st, T.minusSeconds(5), T, pr, List.of(), errors);
	}

	// ---- highlight

	@Test
	void highlightClampsMergesAndFiltersByField() {
		List<MatchRange> r = List.of(new MatchRange(MatchField.NAME, 0, 2), new MatchRange(MatchField.NAME, 2, 4),
				new MatchRange(MatchField.NAME, 8, 30), new MatchRange(MatchField.PACKAGE, 0, 1));
		List<int[]> out = HighlightRanges.forField(r, MatchField.NAME, 10, 0);
		assertEquals(2, out.size());
		assertArrayEquals(new int[] { 0, 4 }, out.get(0));
		assertArrayEquals(new int[] { 8, 2 }, out.get(1));
	}

	@Test
	void highlightOffsetShiftsAndDropsOutOfRange() {
		List<MatchRange> r = List.of(new MatchRange(MatchField.QUALIFIED_NAME, 3, 5),
				new MatchRange(MatchField.QUALIFIED_NAME, 0, 2));
		List<int[]> out = HighlightRanges.forField(r, MatchField.QUALIFIED_NAME, 4, -3);
		assertEquals(1, out.size());
		assertArrayEquals(new int[] { 0, 2 }, out.get(0));
	}

	@Test
	void nameHighlightFallsBackToQualifiedNameRanges() {
		// qualified "ab.cd:fooBar": name "fooBar" starts at 6
		List<MatchRange> r = List.of(new MatchRange(MatchField.QUALIFIED_NAME, 6, 9));
		List<int[]> out = HighlightRanges.forName(r, "ab.cd:fooBar", "fooBar");
		assertEquals(1, out.size());
		assertArrayEquals(new int[] { 0, 3 }, out.get(0));
		assertTrue(HighlightRanges.forName(List.of(), "a:b", "b").isEmpty());
	}

	// ---- ordering

	@Test
	void relevanceOrderIsKeptUntilHeaderClickedAndResetsAfterThirdClick() {
		ScoredArtifact best = sa(rec("Z", "n:zeta", ArtifactType.SERVICE_FLOW, ""), 90);
		ScoredArtifact low = sa(rec("A", "n:alpha", ArtifactType.TRIGGER, ""), 10);
		List<ScoredArtifact> relevance = List.of(best, low);
		ResultOrdering o = new ResultOrdering();
		assertEquals(relevance, o.apply(relevance));
		o.toggle(ResultColumn.NAME);
		assertEquals(List.of(low, best), o.apply(relevance));
		o.toggle(ResultColumn.NAME);
		assertEquals(List.of(best, low), o.apply(relevance)); // descending by name: zeta, alpha
		o.toggle(ResultColumn.NAME);
		assertTrue(o.isRelevance());
		assertEquals(relevance, o.apply(relevance));
		o.toggle(ResultColumn.PACKAGE);
		o.resetToRelevance();
		assertNull(o.column());
	}

	// ---- status text

	@Test
	void statusLineParts() {
		ScanReport ok = report(ScanStatus.SUCCESS, List.of(new PackageScanResult("A", ScanStatus.SUCCESS, 3, 1, null)),
				List.of());
		String s = StatusTextComposer.compose(Connection.CONNECTED, ok, 1234, ZoneOffset.UTC);
		assertTrue(s.contains("Connected"));
		assertTrue(s.contains("Indexed: 1234 items"));
		assertTrue(s.contains("2024-05-06 07:08:09"));
		assertTrue(s.endsWith("Success"));
		assertTrue(StatusTextComposer.compose(Connection.NOT_TESTED, null, -1, ZoneOffset.UTC).contains("No index"));
		assertTrue(StatusTextComposer.compose(Connection.NOT_TESTED, null, 1, ZoneOffset.UTC).contains("Indexed: 1 item"));
		assertFalse(StatusTextComposer.compose(Connection.NOT_TESTED, null, 1, ZoneOffset.UTC).contains("1 items"));
	}

	@Test
	void scanStatusTexts() {
		List<PackageScanResult> pr = List.of(new PackageScanResult("A", ScanStatus.SUCCESS, 1, 1, null),
				new PackageScanResult("B", ScanStatus.FAILED, 0, 1, "timeout"),
				new PackageScanResult("C", ScanStatus.PARTIAL, 2, 1, "some nodes"));
		assertEquals("Partial (2 packages failed)", StatusTextComposer.scanStatusText(report(ScanStatus.PARTIAL, pr, List.of())));
		assertEquals("Partial (1 package failed)", StatusTextComposer.scanStatusText(
				report(ScanStatus.PARTIAL, pr.subList(0, 2), List.of())));
		assertEquals("Failed", StatusTextComposer.scanStatusText(report(ScanStatus.FAILED, List.of(), List.of("x"))));
		assertEquals("Cancelled", StatusTextComposer.scanStatusText(report(ScanStatus.CANCELLED, List.of(), List.of())));
	}

	@Test
	void tooltipListsFailuresAndErrorsAndTruncates() {
		List<PackageScanResult> pr = List.of(new PackageScanResult("B", ScanStatus.FAILED, 0, 1, "timeout"),
				new PackageScanResult("A", ScanStatus.SUCCESS, 1, 1, null));
		ScanReport r = report(ScanStatus.PARTIAL, pr, List.of("e1", "e2", "e3"));
		String t = StatusTextComposer.tooltip(r, 100);
		assertTrue(t.contains("B: FAILED - timeout"));
		assertFalse(t.contains("A:"));
		assertTrue(t.contains("e3"));
		assertTrue(StatusTextComposer.tooltip(r, 2).contains("... and 2 more"));
		assertTrue(StatusTextComposer.tooltip(r, 2).startsWith("Last scan PARTIAL: 4 problems"));
		assertEquals("", StatusTextComposer.tooltip(null, 5));
		assertEquals("", StatusTextComposer.tooltip(report(ScanStatus.SUCCESS, List.of(), List.of()), 5));
	}

	@Test
	void progressAndSummary() {
		assertEquals("Scanning WmFoo (package 3 of 10), 42 artifacts found",
				StatusTextComposer.progress(new ScanProgress("p", "WmFoo", 2, 10, 42)));
		assertEquals("Scanning, 0 artifacts found", StatusTextComposer.progress(new ScanProgress("p", "", 0, 0, 0)));
		assertEquals("Showing first 200 of 500 matches", StatusTextComposer.resultsSummary(200, 500, false));
		assertEquals("1 result", StatusTextComposer.resultsSummary(1, 1, false));
		assertEquals("", StatusTextComposer.resultsSummary(5, 5, true));
	}

	// ---- format

	@Test
	void copyFormats() {
		ArtifactRecord r = rec("MyPkg", "my.ns:doIt", ArtifactType.SERVICE_FLOW, "line1\n  line2");
		assertEquals("my.ns:doIt", ArtifactFormat.qualifiedName(r));
		assertEquals("my/ns/doIt", ArtifactFormat.copyPath(r));
		assertEquals("line1 line2", ArtifactFormat.oneLine(r.description()));
		String d = ArtifactFormat.detailsText(r, ZoneOffset.UTC);
		assertTrue(d.contains("Package: MyPkg"));
		assertTrue(d.contains("Type: Flow Service (service.flow)"));
	}

	@Test
	void iconGroups() {
		assertEquals("service", IconKeys.groupFor(ArtifactType.SERVICE_ADAPTER));
		assertEquals("document", IconKeys.groupFor(ArtifactType.DOCUMENT_TYPE));
		assertEquals("document", IconKeys.groupFor(ArtifactType.SPECIFICATION));
		assertEquals("schema", IconKeys.groupFor(ArtifactType.SCHEMA_JSON));
		assertEquals("adapter", IconKeys.groupFor(ArtifactType.ADAPTER_CONNECTION));
		assertEquals("trigger", IconKeys.groupFor(ArtifactType.TRIGGER));
		assertEquals("schedule", IconKeys.groupFor(ArtifactType.SCHEDULE));
		assertEquals("folder", IconKeys.groupFor(ArtifactType.FOLDER));
		assertEquals("unknown", IconKeys.groupFor(ArtifactType.of("something.new")));
	}

	// ---- filter options

	@Test
	void filterOptionsFromIndex() {
		List<ArtifactRecord> recs = List.of(rec("B", "a.b:x", ArtifactType.TRIGGER, ""),
				rec("A", "a.c:y", ArtifactType.SERVICE_FLOW, ""), rec("A", "z:q", ArtifactType.SERVICE_FLOW, ""));
		ArtifactIndex idx = new ArtifactIndex() {
			@Override
			public String profileId() {
				return "p";
			}

			@Override
			public int size() {
				return recs.size();
			}

			@Override
			public Optional<ArtifactRecord> get(ArtifactId id) {
				return Optional.empty();
			}

			@Override
			public List<PackageInfo> packages() {
				return List.of(new PackageInfo("Empty", "", true, null, null));
			}

			@Override
			public java.util.Iterator<ArtifactRecord> iterator() {
				return new ArrayList<>(recs).iterator();
			}
		};
		FilterOptions fo = FilterOptions.from(idx);
		assertEquals(List.of("Flow Service", "Trigger"), fo.types().stream().map(ArtifactType::displayName).toList());
		assertEquals(List.of("A", "B", "Empty"), fo.packages());
		assertEquals(List.of("a", "z"), fo.namespaces());
	}

	// ---- columns, path, folders, scan report

	@Test
	void columnOrderIsPackageTypeNamePathAndThereIsNoDescriptionColumn() {
		assertEquals(List.of("Package", "Type", "Name", "Path"),
				java.util.Arrays.stream(ResultColumn.values()).map(ResultColumn::title).toList());
	}

	@Test
	void relativePathUsesSlashesAndNeverRepeatsName() {
		ArtifactRecord r = rec("P", "a.b.c:svc", ArtifactType.SERVICE_FLOW, "");
		assertEquals("a/b/c", ArtifactFormat.relativePath(r));
		assertEquals("a/b/c", ArtifactFormat.pathCell(r));
		assertEquals("a/b/c/svc", ArtifactFormat.copyPath(r));
		assertEquals("a.b.c:svc", ArtifactFormat.qualifiedName(r));
		ArtifactRecord root = rec("P", "svc", ArtifactType.SERVICE_FLOW, "");
		assertEquals("", ArtifactFormat.relativePath(root));
		assertEquals("/", ArtifactFormat.pathCell(root));
		assertEquals("svc", ArtifactFormat.copyPath(root));
		// namespace missing on the record: derived from the qualified name
		ArtifactRecord bare = ArtifactRecord.builder(new ArtifactId("p", "P", "x.y:z"), "z").build();
		assertEquals("x/y", ArtifactFormat.relativePath(bare));
		String d = ArtifactFormat.detailsText(r, ZoneOffset.UTC);
		assertTrue(d.indexOf("Package:") < d.indexOf("Type:") && d.indexOf("Type:") < d.indexOf("Name:")
				&& d.indexOf("Name:") < d.indexOf("Path: a/b/c"));
	}

	@Test
	void pathColumnSortsByRelativePath() {
		ScoredArtifact deep = sa(rec("P", "b.c:x", ArtifactType.TRIGGER, ""), 1);
		ScoredArtifact shallow = sa(rec("P", "a:y", ArtifactType.TRIGGER, ""), 1);
		ResultOrdering o = new ResultOrdering();
		o.toggle(ResultColumn.PATH);
		assertEquals(List.of(shallow, deep), o.apply(List.of(deep, shallow)));
	}

	@Test
	void pathHighlightOnlyWhenOffsetsMap() {
		// qualified "ab.cd:foo": path "ab/cd" shares offsets 0..5
		List<MatchRange> r = List.of(new MatchRange(MatchField.QUALIFIED_NAME, 3, 5),
				new MatchRange(MatchField.QUALIFIED_NAME, 6, 9));
		List<int[]> out = HighlightRanges.forPath(r, "ab.cd:foo", "ab.cd", "ab/cd");
		assertEquals(1, out.size());
		assertArrayEquals(new int[] { 3, 2 }, out.get(0));
		assertTrue(HighlightRanges.forPath(r, "ab.cd:foo", "ab.cd", "other").isEmpty());
		assertTrue(HighlightRanges.forPath(r, "ab.cd:foo", "", "/").isEmpty());
	}

	@Test
	void foldersAreNotItems() {
		ArtifactRecord folder = rec("P", "a.b", ArtifactType.FOLDER, "");
		ArtifactRecord item = rec("P", "a.b:svc", ArtifactType.SERVICE_FLOW, "");
		assertFalse(ItemFilter.excludeFolders().accepts(folder));
		assertTrue(ItemFilter.excludeFolders().accepts(item));
		assertFalse(ItemFilter.isItemType(ArtifactType.FOLDER));
		List<ArtifactRecord> recs = List.of(folder, item, rec("P", "q:t", ArtifactType.TRIGGER, ""));
		ArtifactIndex idx = new ArtifactIndex() {
			@Override
			public String profileId() {
				return "p";
			}

			@Override
			public int size() {
				return recs.size();
			}

			@Override
			public Optional<ArtifactRecord> get(ArtifactId id) {
				return Optional.empty();
			}

			@Override
			public List<PackageInfo> packages() {
				return List.of();
			}

			@Override
			public java.util.Iterator<ArtifactRecord> iterator() {
				return recs.iterator();
			}
		};
		FilterOptions fo = FilterOptions.from(idx);
		assertEquals(2, fo.itemCount());
		assertEquals(List.of("Flow Service", "Trigger"), fo.types().stream().map(ArtifactType::displayName).toList());
		assertFalse(fo.types().contains(ArtifactType.FOLDER));
	}

	@Test
	void badScanIsObviousInStatusLine() {
		ScanReport partial = report(ScanStatus.PARTIAL,
				List.of(new PackageScanResult("B", ScanStatus.FAILED, 0, 1, "timeout")), List.of("e1"));
		String s = StatusTextComposer.compose(Connection.CONNECTED, partial, 5, ZoneOffset.UTC);
		assertTrue(s.contains("SCAN PARTIAL: 2 problems"));
		assertTrue(s.contains("Copy scan report"));
		ScanReport failed = report(ScanStatus.FAILED, List.of(), List.of("auth failed"));
		assertTrue(StatusTextComposer.compose(Connection.FAILED, failed, -1, ZoneOffset.UTC).contains("SCAN FAILED: 1 problem "));
		ScanReport ok = report(ScanStatus.SUCCESS, List.of(), List.of());
		assertFalse(StatusTextComposer.compose(Connection.CONNECTED, ok, 5, ZoneOffset.UTC).contains("SCAN"));
	}

	@Test
	void tooltipShowsFirstTwentyAndTotal() {
		List<String> errs = new ArrayList<>();
		for (int i = 1; i <= 25; i++) {
			errs.add("err" + i);
		}
		String t = StatusTextComposer.tooltip(report(ScanStatus.FAILED, List.of(), errs), 20);
		assertTrue(t.startsWith("Last scan FAILED: 25 problems"));
		assertTrue(t.contains("err20\n"));
		assertFalse(t.contains("err21"));
		assertTrue(t.contains("... and 5 more"));
	}

	@Test
	void fullReportHasEverythingAndNoSecrets() {
		ScanReport r = new ScanReport("prof1", ScanStatus.PARTIAL, T.minusSeconds(5), T,
				List.of(new PackageScanResult("A", ScanStatus.SUCCESS, 3, 10, null),
						new PackageScanResult("B", ScanStatus.FAILED, 0, 20, "timeout")),
				List.of("Skipped1"), List.of("e1 password=hunter2", "e2 at http://u:secret@host/x"));
		String t = StatusTextComposer.fullReport(r, ZoneOffset.UTC);
		for (String must : new String[] { "Profile id: prof1", "Status: PARTIAL", "Started: 2024-05-06 07:08:04",
				"Ended: 2024-05-06 07:08:09", "Duration: 5000 ms", "A: SUCCESS, 3 records", "B: FAILED, 0 records",
				"timeout", "Skipped1", "e1", "e2", "Errors: 2" }) {
			assertTrue(t.contains(must), must);
		}
		assertFalse(t.contains("hunter2"));
		assertFalse(t.contains("secret@"));
		assertEquals("No scan report available.", StatusTextComposer.fullReport(null, ZoneOffset.UTC));
	}
}
