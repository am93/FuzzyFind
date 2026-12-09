package org.brlog.fuzzyfind.tests.connector;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;

import org.brlog.fuzzyfind.connector.ScanTrace;
import org.junit.jupiter.api.Test;

class ScanTraceTest {
	private static Map<String, String> params(String pkg, String ifc) {
		Map<String, String> m = new LinkedHashMap<>();
		m.put("package", pkg);
		if (ifc != null) {
			m.put("interface", ifc);
		}
		return m;
	}

	@Test
	void sampleIsTruncatedToMaxSampleCharacters() {
		ScanTrace t = new ScanTrace();
		t.record("wm.server.ns:getNodeList", params("P", null), 200, 9000, 5, null, "x".repeat(9000));
		String out = t.render();
		assertTrue(out.contains("x".repeat(ScanTrace.MAX_SAMPLE) + "...[truncated]"), out.length() + "");
		assertFalse(out.contains("x".repeat(ScanTrace.MAX_SAMPLE + 1)));
	}

	@Test
	void sizeIsBoundedAndOverflowIsCounted() {
		ScanTrace t = new ScanTrace();
		for (int i = 0; i < 20_000; i++) {
			ScanTrace.Entry e = t.record("wm.server.ns:getNodeList", params("P", "f" + i), 200, 100, 1, null, "body");
			t.sample(e, "y".repeat(1000));
		}
		String out = t.render();
		assertTrue(out.length() <= ScanTrace.MAX_CHARS + 2000, "" + out.length());
		assertTrue(out.contains("more request(s) not recorded"));
		assertEquals(20_000, t.size());
	}

	@Test
	void onlyTheFirstDistinctShapesAreSampledAutomatically() {
		ScanTrace t = new ScanTrace();
		for (int i = 0; i < 5; i++) {
			t.record("wm.server.ns:getNodeList", params("P", "f" + i), 200, 4, 1, null, "BODY" + i);
		}
		String out = t.render();
		assertTrue(out.contains("body: BODY0"));
		assertFalse(out.contains("BODY1"), out); // same shape, no further automatic sample
	}

	@Test
	void credentialsAndAuthorizationTextNeverAppear() {
		ScanTrace t = new ScanTrace();
		t.record("wm.server.ns:getNodeList", params("P", "password=hunter2"), 200, 10, 1, "note Authorization: Basic dGVzdDpwdw==",
				"{\"msg\":\"Authorization: Basic dGVzdDpwdw==\",\"password\":\"hunter2\",\"AUTHORIZATION\":\"x\"}");
		String out = t.render();
		assertFalse(out.toLowerCase().contains("authorization"), out);
		assertFalse(out.contains("dGVzdDpwdw"), out);
		assertFalse(out.contains("hunter2"), out);
	}

	@Test
	void samplesAreRedactedAndLeadWithAReviewNote() {
		ScanTrace t = new ScanTrace();
		String body = "{\"connectionURL\":\"jdbc:oracle:thin:@db1.internal:1521/X\",\"password\":\"hunter2\","
				+ "\"dbUser\":\"scott\",\"host\":\"10.1.2.3\",\"mail\":\"a.b@corp.example\",\"type\":\"adapter\"}";
		t.record("pub.scheduler:getUserTaskList", params("P", null), 200, body.length(), 1, null, body);
		String out = t.render();
		assertTrue(out.contains("review before sharing"), out);
		assertFalse(out.contains("hunter2"), out);
		assertFalse(out.contains("scott"), out);
		assertFalse(out.contains("db1.internal"), out);
		assertFalse(out.contains("10.1.2.3"), out);
		assertFalse(out.contains("corp.example"), out);
		assertTrue(out.contains("adapter"), out); // type information stays for diagnostics
	}

	@Test
	void controlCharactersNeverReachTheClipboardText() {
		ScanTrace t = new ScanTrace();
		t.record("wm.server.ns:getNodeList", params("P", null), 200, 10, 1, null, "a\u001b[31mred\u0007\u202Eb\r\nc");
		String out = t.render();
		assertFalse(out.contains("\u001b"));
		assertFalse(out.contains("\u0007"));
		assertFalse(out.contains("\u202E"));
	}

	@Test
	void suspectSampleCountIsBounded() {
		ScanTrace t = new ScanTrace();
		for (int i = 0; i < 200; i++) {
			ScanTrace.Entry e = t.record("wm.server.ns:getNodeList", params("P", "f" + i), 200, 5, 1, null, null);
			t.sample(e, "BODY" + i);
		}
		int n = t.render().split("body: ", -1).length - 1;
		assertTrue(n <= ScanTrace.MAX_SUSPECT_SAMPLES + ScanTrace.MAX_SHAPE_SAMPLES, "" + n);
	}
}
