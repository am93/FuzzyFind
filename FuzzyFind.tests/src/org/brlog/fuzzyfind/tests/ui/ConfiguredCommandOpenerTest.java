package org.brlog.fuzzyfind.tests.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.brlog.fuzzyfind.model.ArtifactId;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.ArtifactType;
import org.brlog.fuzzyfind.prefs.OpenerSettings;
import org.brlog.fuzzyfind.ui.open.ConfiguredCommandOpener;
import org.brlog.fuzzyfind.ui.open.NoopOpener;
import org.brlog.fuzzyfind.ui.open.OpenFeedback;
import org.brlog.fuzzyfind.ui.open.OpenResult;
import org.brlog.fuzzyfind.ui.open.OpenerRegistry;
import org.eclipse.core.commands.ExecutionException;
import org.eclipse.core.commands.NotEnabledException;
import org.eclipse.core.commands.NotHandledException;
import org.eclipse.core.commands.common.NotDefinedException;
import org.junit.jupiter.api.Test;

class ConfiguredCommandOpenerTest {
	private static final ArtifactRecord REC = ArtifactRecord.builder(new ArtifactId("p", "Pkg", "ns.sub:name"), "name")
			.type(ArtifactType.SERVICE_FLOW).build();

	private final List<String> log = new ArrayList<>();

	private ConfiguredCommandOpener opener(OpenerSettings s, ConfiguredCommandOpener.CommandRunner r) {
		return new ConfiguredCommandOpener(() -> s, r, v -> log.add("view:" + v), t -> log.add("clip:" + t));
	}

	@Test
	void settingsParsingTrimsAndDropsInvalidIds() {
		OpenerSettings s = OpenerSettings.of("  a.b.cmd ", " p ", null);
		assertEquals("a.b.cmd", s.commandId());
		assertEquals("p", s.parameterId());
		assertEquals("", s.viewId());
		assertTrue(s.isConfigured());
		assertFalse(OpenerSettings.of("bad id", "", "").isConfigured());
		assertFalse(OpenerSettings.none().isConfigured());
		assertFalse(OpenerSettings.of("", "param", "view").isConfigured());
		assertEquals(null, OpenerSettings.validateId(""));
		assertTrue(OpenerSettings.validateId("a b") != null);
		assertTrue(OpenerSettings.validateId("x".repeat(300)) != null);
	}

	@Test
	void notConfiguredCannotOpenAndReportsHowToConfigure() {
		ConfiguredCommandOpener o = opener(OpenerSettings.none(), (c, p, v) -> log.add("run"));
		assertFalse(o.canOpen(REC));
		assertEquals(NoopOpener.MESSAGE, o.open(REC).message());
		assertTrue(log.isEmpty());
	}

	@Test
	void configuredRunsViewThenClipboardThenCommandWithQualifiedName() {
		ConfiguredCommandOpener o = opener(OpenerSettings.of("cmd.id", "nameParam", "view.id"),
				(c, p, v) -> log.add("run:" + c + ":" + p + ":" + v));
		assertTrue(o.canOpen(REC));
		assertTrue(o.open(REC).isOpened());
		assertEquals(List.of("view:view.id", "clip:ns.sub:name", "run:cmd.id:nameParam:ns.sub:name"), log);
	}

	@Test
	void withoutParameterIdCommandRunsWithoutParameters() {
		ConfiguredCommandOpener o = opener(OpenerSettings.of("cmd.id", "", ""),
				(c, p, v) -> log.add("run:" + c + ":" + p));
		o.open(REC);
		assertEquals(List.of("clip:ns.sub:name", "run:cmd.id:null"), log);
	}

	@Test
	void expectedCommandFailuresBecomeUnsupportedWithPreciseMessages() throws Exception {
		OpenerSettings s = OpenerSettings.of("cmd.id", "pp", "");
		String m1 = opener(s, (c, p, v) -> {
			throw new NotDefinedException("x");
		}).open(REC).message();
		assertTrue(m1.contains("'cmd.id' is not defined") && m1.contains("copied to the clipboard"), m1);
		String m2 = opener(s, (c, p, v) -> {
			throw new NotEnabledException("x");
		}).open(REC).message();
		assertTrue(m2.contains("not enabled"), m2);
		String m3 = opener(s, (c, p, v) -> {
			throw new NotHandledException("x");
		}).open(REC).message();
		assertTrue(m3.contains("no active handler"), m3);
		String m4 = opener(s, (c, p, v) -> {
			throw new ConfiguredCommandOpener.UnknownParameterException("Declared parameters: a.");
		}).open(REC).message();
		assertTrue(m4.contains("no parameter 'pp'") && m4.contains("Declared parameters: a."), m4);
		String m5 = opener(s, (c, p, v) -> {
			throw new ExecutionException("boom", new IllegalStateException("password=hunter22"));
		}).open(REC).message();
		assertTrue(m5.contains("failed while running") && !m5.contains("hunter22"), m5);
		OpenResult r6 = opener(s, (c, p, v) -> {
			throw new IllegalArgumentException("oops");
		}).open(REC);
		assertFalse(r6.isOpened());
	}

	@Test
	void viewAndClipboardFailuresAreNonFatal() {
		ConfiguredCommandOpener o = new ConfiguredCommandOpener(() -> OpenerSettings.of("c", "p", "v"), (c, p, v) -> log.add("run"),
				v -> {
					throw new IllegalStateException("no page");
				}, t -> {
					throw new IllegalStateException("no clipboard");
				});
		assertTrue(o.open(REC).isOpened());
		assertEquals(List.of("run"), log);
	}

	@Test
	void registryOrderExtensionBeforeBuiltInAndNoopWhenNothingApplies() {
		OpenerRegistry reg = new OpenerRegistry();
		reg.add("*", opener(OpenerSettings.none(), (c, p, v) -> {
		}));
		assertFalse(reg.canOpen(REC));
		assertEquals(NoopOpener.MESSAGE, reg.open(REC).message());
		reg.add("*", opener(OpenerSettings.of("c", "", ""), (c, p, v) -> log.add("configured")));
		assertTrue(reg.canOpen(REC));
		reg.open(REC);
		assertTrue(log.contains("configured"));
	}

	@Test
	void feedbackMentionsClipboardPaste() {
		String m = OpenFeedback.unsupportedWithCopy(OpenResult.unsupported("Nope."), true);
		assertTrue(m.startsWith("Name copied to clipboard"));
		assertTrue(m.contains("Open Integration Server Element dialog"));
		assertTrue(m.endsWith("Nope."));
		assertEquals("Nope.", OpenFeedback.unsupportedWithCopy(OpenResult.unsupported("Nope."), false));
	}

	@Test
	void serverSuppliedNameIsSanitizedBeforeClipboardAndCommandParameter() {
		ArtifactRecord evil = ArtifactRecord
				.builder(new ArtifactId("p", "Pkg", "ns:na\nme\u001b[2J;rm -rf ~"), "name").type(ArtifactType.SERVICE_FLOW)
				.build();
		ConfiguredCommandOpener o = opener(OpenerSettings.of("cmd.id", "nameParam", ""),
				(c, p, v) -> log.add("run:" + v));
		assertTrue(o.open(evil).isOpened());
		assertEquals(List.of("clip:ns:name[2J;rm -rf ~", "run:ns:name[2J;rm -rf ~"), log);
	}
}
