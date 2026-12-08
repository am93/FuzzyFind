package org.brlog.fuzzyfind.tests.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.brlog.fuzzyfind.model.ArtifactId;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.ArtifactType;
import org.brlog.fuzzyfind.ui.open.ArtifactOpener;
import org.brlog.fuzzyfind.ui.open.NoopOpener;
import org.brlog.fuzzyfind.ui.open.OpenResult;
import org.brlog.fuzzyfind.ui.open.OpenerRegistry;
import org.junit.jupiter.api.Test;

class OpenerRegistryTest {
	private static ArtifactRecord rec(ArtifactType t) {
		return ArtifactRecord.builder(new ArtifactId("p", "pk", "n:x"), "x").type(t).build();
	}

	private static ArtifactOpener always(String tag) {
		return new ArtifactOpener() {
			@Override
			public boolean canOpen(ArtifactRecord r) {
				return true;
			}

			@Override
			public OpenResult open(ArtifactRecord r) {
				return OpenResult.unsupported(tag);
			}
		};
	}

	@Test
	void noContributionReportsUnsupportedAndNeverClaimsToOpen() {
		OpenerRegistry reg = new OpenerRegistry();
		assertFalse(reg.canOpen(rec(ArtifactType.SERVICE_FLOW)));
		OpenResult r = reg.open(rec(ArtifactType.SERVICE_FLOW));
		assertFalse(r.isOpened());
		assertEquals(NoopOpener.MESSAGE, r.message());
		assertTrue(NoopOpener.MESSAGE.startsWith("Opening in Designer is not available"));
		assertTrue(NoopOpener.MESSAGE.contains("Copy Designer integration report"));
		assertTrue(NoopOpener.MESSAGE.contains("configure"));
	}

	@Test
	void typesAttributeRestrictsContribution() {
		OpenerRegistry reg = new OpenerRegistry();
		reg.add("service.flow, trigger", always("A"));
		assertTrue(reg.canOpen(rec(ArtifactType.SERVICE_FLOW)));
		assertTrue(reg.canOpen(rec(ArtifactType.TRIGGER)));
		assertFalse(reg.canOpen(rec(ArtifactType.SCHEDULE)));
		assertEquals("A", reg.open(rec(ArtifactType.TRIGGER)).message());
	}

	@Test
	void wildcardAndEmptyMeanAllTypesAndFirstWins() {
		OpenerRegistry reg = new OpenerRegistry();
		reg.add("*", always("first"));
		reg.add(null, always("second"));
		assertTrue(reg.canOpen(rec(ArtifactType.SCHEDULE)));
		assertEquals("first", reg.open(rec(ArtifactType.SCHEDULE)).message());
	}

	@Test
	void faultyContributionDoesNotBreakTheRegistry() {
		OpenerRegistry reg = new OpenerRegistry();
		reg.add(null, new ArtifactOpener() {
			@Override
			public boolean canOpen(ArtifactRecord r) {
				throw new IllegalStateException("boom");
			}

			@Override
			public OpenResult open(ArtifactRecord r) {
				return OpenResult.opened();
			}
		});
		assertFalse(reg.canOpen(rec(ArtifactType.TRIGGER)));
	}
}
