package org.brlog.fuzzyfind.tests.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.brlog.fuzzyfind.ui.probe.ProbeData;
import org.brlog.fuzzyfind.ui.probe.ProbeFilter;
import org.brlog.fuzzyfind.ui.probe.ProbeReport;
import org.junit.jupiter.api.Test;

class ProbeReportTest {
	@Test
	void vendorBundleFilter() {
		assertTrue(ProbeFilter.isVendorBundle("com.softwareag.designer.core", "", ""));
		assertTrue(ProbeFilter.isVendorBundle("x.y", "Software AG", ""));
		assertTrue(ProbeFilter.isVendorBundle("com.wm.dev.nav", null, null));
		assertTrue(ProbeFilter.isVendorBundle("a.b", "IBM Corp.", "x"));
		assertTrue(ProbeFilter.isVendorBundle("a.b", "x", "webMethods Designer"));
		assertFalse(ProbeFilter.isVendorBundle("org.eclipse.ui", "Eclipse.org", "UI"));
		assertFalse(ProbeFilter.isVendorBundle("com.ibm.icu", "IBM", "ICU"));
		assertFalse(ProbeFilter.isVendorBundle("com.wmware.x", "", ""));
	}

	@Test
	void commandFilterMatchesWholeWordsAndPrefixes() {
		assertTrue(ProbeFilter.isInterestingCommand("org.eclipse.ui.navigate.openResource", "Open Resource", "Navigate"));
		assertTrue(ProbeFilter.isInterestingCommand("a.b.gotoNode", "", ""));
		assertTrue(ProbeFilter.isInterestingCommand("a.b.c", "Go to element", ""));
		assertTrue(ProbeFilter.isInterestingCommand("com.wm.x.cmd", "", ""));
		assertTrue(ProbeFilter.isInterestingCommand("a.b", "Find Services", ""));
		assertFalse(ProbeFilter.isInterestingCommand("org.eclipse.ui.edit.copy", "Copy", "Edit"));
		assertFalse(ProbeFilter.isInterestingCommand("a.b", "Google things", "category"));
		assertFalse(ProbeFilter.isInterestingCommand(null, null, null));
	}

	private static ProbeData sample() {
		ProbeData d = new ProbeData();
		d.productId = "com.softwareag.designer.product";
		d.platformVersion = "org.eclipse.platform 4.25.0";
		d.bundles.add(new ProbeData.BundleInfo("org.eclipse.ui", "3.0", "ACTIVE", "Eclipse.org", "UI"));
		d.bundles.add(new ProbeData.BundleInfo("com.softwareag.nav", "1.2.3", "RESOLVED", "Software AG", "Nav"));
		d.views.add(new ProbeData.Entry("com.softwareag.nav.view", "Package Navigator", ""));
		d.commands.add(new ProbeData.Entry("com.softwareag.nav.open", "Open Element", "cat / SAG"));
		d.commands.add(new ProbeData.Entry("org.eclipse.ui.edit.copy", "Copy", "edit / Edit"));
		d.bindings.add(new ProbeData.Entry("com.softwareag.nav.open", "Ctrl+Shift+T", "ctx"));
		d.bindings.add(new ProbeData.Entry("org.eclipse.ui.edit.copy", "Ctrl+C", "ctx"));
		d.definedExtensionPoints.add(new ProbeData.Entry("com.softwareag.nav.ext", "com.softwareag.nav", ""));
		d.workspaceProjects.add(new ProbeData.Entry("MyPkg", "open", "com.x.nature"));
		d.workspaceLayout.add(new ProbeData.Entry("MyPkg", "ns/name/node.ndf", "com.x.editor"));
		d.unavailable.put("Editors", "NullPointerException");
		return d;
	}

	@Test
	void reportContainsOnlyFilteredEntries() {
		String r = ProbeReport.format(sample(), null, null);
		assertTrue(r.contains("com.softwareag.nav | 1.2.3 | RESOLVED | Software AG | Nav"));
		assertFalse(r.contains("org.eclipse.ui | 3.0"));
		assertTrue(r.contains("(1 of 2 installed)"));
		assertTrue(r.contains("com.softwareag.nav.open | Open Element | cat / SAG"));
		assertFalse(r.contains("org.eclipse.ui.edit.copy"));
		assertTrue(r.contains("com.softwareag.nav.open | Ctrl+Shift+T | ctx"));
		assertFalse(r.contains("Ctrl+C"));
		assertTrue(r.contains("com.softwareag.nav.view | Package Navigator"));
		assertTrue(r.contains("MyPkg | open | com.x.nature"));
		assertTrue(r.contains("MyPkg | ns/name/node.ndf | com.x.editor"));
		assertTrue(r.contains("Editors: NullPointerException"));
		assertTrue(r.contains("com.softwareag.designer.product"));
	}

	@Test
	void reportScrubsCredentialsAndUserPaths() {
		ProbeData d = sample();
		d.productName = "https://admin:secret99@host/x password=hunter22";
		d.bundles.add(new ProbeData.BundleInfo("com.softwareag.p", "1", "ACTIVE", "Software AG",
				"see /Users/jdoe/ws and C:\\Users\\jdoe\\ws and /home/jdoe/x as jdoe"));
		String r = ProbeReport.format(d, "/Users/jdoe", "jdoe");
		assertFalse(r.contains("secret99"));
		assertFalse(r.contains("hunter22"));
		assertFalse(r.contains("jdoe"), r);
	}

	@Test
	void largeListsAreCapped() {
		ProbeData d = new ProbeData();
		for (int i = 0; i < ProbeReport.MAX_LINES + 10; i++) {
			d.views.add(new ProbeData.Entry("v" + i, "n", ""));
		}
		String r = ProbeReport.format(d, null, null);
		assertTrue(r.contains("... 10 more not shown"));
		assertEquals(0, r.indexOf("FuzzyFind Designer integration report"));
	}
}
