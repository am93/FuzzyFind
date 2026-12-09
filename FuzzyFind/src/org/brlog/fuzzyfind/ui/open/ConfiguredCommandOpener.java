package org.brlog.fuzzyfind.ui.open;

import java.util.function.Consumer;
import java.util.function.Supplier;

import org.brlog.fuzzyfind.connector.CredentialScrubber;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.prefs.OpenerSettings;
import org.eclipse.core.commands.ExecutionException;
import org.eclipse.core.commands.NotEnabledException;
import org.eclipse.core.commands.NotHandledException;
import org.eclipse.core.commands.common.NotDefinedException;

/**
 * Generic opener driven by user-supplied preferences: optionally shows a view, then runs an Eclipse command with the
 * qualified name ({@code ns.sub:name}) as the value of one command parameter. Nothing about Designer is assumed: the
 * ids come from the user (see docs/DESIGNER-INTEGRATION.md) and the result of the command is not verified, only
 * that it ran without an exception. The qualified name is always copied to the clipboard first as a fallback.
 * All collaborators are injected, so the decision logic is SWT-free and unit tested.
 */
public final class ConfiguredCommandOpener implements ArtifactOpener {
	/** Runs a command; implemented on top of {@code IHandlerService} in {@link WorkbenchOpenerSupport}. */
	public interface CommandRunner {
		/**
		 * @param parameterId id of the command parameter, or null/empty to run without parameters
		 * @param value value for that parameter
		 * @throws UnknownParameterException the command exists but has no such parameter
		 */
		void run(String commandId, String parameterId, String value) throws NotDefinedException, NotEnabledException,
				NotHandledException, ExecutionException, UnknownParameterException;
	}

	/** Shows a view; implemented with {@code IWorkbenchPage.showView}. */
	public interface ViewRevealer {
		void reveal(String viewId) throws Exception; // NOSONAR: any failure is reported to the user
	}

	/** The command does not declare the configured parameter id. */
	public static final class UnknownParameterException extends Exception {
		private static final long serialVersionUID = 1L;

		public UnknownParameterException(String message) {
			super(message);
		}
	}

	private final Supplier<OpenerSettings> settings;
	private final CommandRunner runner;
	private final ViewRevealer revealer;
	private final Consumer<String> clipboard;

	public ConfiguredCommandOpener(Supplier<OpenerSettings> settings, CommandRunner runner, ViewRevealer revealer,
			Consumer<String> clipboard) {
		this.settings = settings;
		this.runner = runner;
		this.revealer = revealer;
		this.clipboard = clipboard;
	}

	@Override
	public boolean canOpen(ArtifactRecord record) {
		return settings.get().isConfigured();
	}

	@Override
	public OpenResult open(ArtifactRecord record) {
		OpenerSettings s = settings.get();
		if (!s.isConfigured()) {
			return OpenResult.unsupported(NoopOpener.MESSAGE);
		}
		String name = org.brlog.fuzzyfind.model.SafeText.sanitizeName(record.id().qualifiedName());
		String viewNote = ""; //$NON-NLS-1$
		if (!s.viewId().isEmpty()) {
			try {
				revealer.reveal(s.viewId());
			} catch (Exception e) {
				viewNote = " (View '" + s.viewId() + "' could not be shown: " + describe(e) + ")"; //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
			}
		}
		boolean copied = copy(name);
		String paste = copied ? " The name was copied to the clipboard." : ""; //$NON-NLS-1$ //$NON-NLS-2$
		String cmd = "Command '" + s.commandId() + "'"; //$NON-NLS-1$ //$NON-NLS-2$
		try {
			runner.run(s.commandId(), s.parameterId().isEmpty() ? null : s.parameterId(), name);
			return OpenResult.opened();
		} catch (NotDefinedException e) {
			return fail(cmd + " is not defined in this workbench (wrong id, or the bundle that contributes it is not installed)." + paste + viewNote);
		} catch (NotEnabledException e) {
			return fail(cmd + " is defined but not enabled in the current context (it may need a particular view or selection to be active)." + paste + viewNote);
		} catch (NotHandledException e) {
			return fail(cmd + " is defined but has no active handler in the current context." + paste + viewNote);
		} catch (UnknownParameterException e) {
			return fail(cmd + " has no parameter '" + s.parameterId() + "'. " + e.getMessage() + paste + viewNote);
		} catch (ExecutionException e) {
			return fail(cmd + " failed while running: " + describe(e.getCause() != null ? e.getCause() : e) + "." + paste + viewNote);
		} catch (RuntimeException e) {
			return fail(cmd + " failed unexpectedly: " + describe(e) + "." + paste + viewNote);
		}
	}

	private boolean copy(String text) {
		try {
			clipboard.accept(text);
			return true;
		} catch (RuntimeException e) {
			return false;
		}
	}

	private static OpenResult fail(String message) {
		return OpenResult.unsupported(message);
	}

	private static String describe(Throwable t) {
		String m = t.getMessage();
		String text = t.getClass().getSimpleName() + (m == null || m.isEmpty() ? "" : ": " + m); //$NON-NLS-1$ //$NON-NLS-2$
		String scrubbed = CredentialScrubber.scrub(text);
		return scrubbed.length() > 200 ? scrubbed.substring(0, 200) + "..." : scrubbed; //$NON-NLS-1$
	}
}
