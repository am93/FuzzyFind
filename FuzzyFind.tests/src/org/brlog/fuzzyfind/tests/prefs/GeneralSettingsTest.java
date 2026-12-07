package org.brlog.fuzzyfind.tests.prefs;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.brlog.fuzzyfind.prefs.GeneralSettings;
import org.junit.jupiter.api.Test;

class GeneralSettingsTest {
	@Test
	void defaultsMatchSpec() {
		GeneralSettings d = GeneralSettings.defaults();
		assertEquals(200, d.resultLimit());
		assertEquals(150, d.debounceMs());
		assertEquals(1, d.maxParallelRequests());
		assertEquals("", d.defaultTypeFilter());
	}

	@Test
	void valuesAreClamped() {
		GeneralSettings s = new GeneralSettings(-5, 99999, null, true, false, 100, 0, 99999);
		assertEquals(1, s.resultLimit());
		assertEquals(2000, s.debounceMs());
		assertEquals(8, s.maxParallelRequests());
		assertEquals(1, s.connectTimeoutSec());
		assertEquals(3600, s.readTimeoutSec());
		assertEquals("", s.defaultTypeFilter());
	}

	@Test
	void onlyViewSettingsAffectAnOpenView() {
		org.junit.jupiter.api.Assertions.assertTrue(GeneralSettings.affectsView(GeneralSettings.RESULT_LIMIT));
		org.junit.jupiter.api.Assertions.assertTrue(GeneralSettings.affectsView(GeneralSettings.HIGHLIGHT));
		org.junit.jupiter.api.Assertions.assertTrue(GeneralSettings.affectsView(null));
		org.junit.jupiter.api.Assertions.assertFalse(GeneralSettings.affectsView("profiles.document"));
		org.junit.jupiter.api.Assertions.assertFalse(GeneralSettings.affectsView("lastSelected"));
		org.junit.jupiter.api.Assertions.assertFalse(GeneralSettings.affectsView(GeneralSettings.MAX_PARALLEL));
	}
}
