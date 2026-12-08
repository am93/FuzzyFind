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
	void sampleIsTruncatedTo1500Characters() {
		ScanTrace t = new ScanTrace();
		t.record("wm.server.ns:getNodeList", params("P", null), 200, 9000, 5, null, "x".repeat(9000));
		String out = t.render();
		assertTrue(out.contains("x".repeat(1500) + "...[truncated]"), out.length() + "");
		assertFalse(out.contains("x".repeat(1501)));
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
}
