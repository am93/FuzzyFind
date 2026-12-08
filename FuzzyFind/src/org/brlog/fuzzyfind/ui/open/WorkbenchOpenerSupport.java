package org.brlog.fuzzyfind.ui.open;

import java.util.Collections;

import org.brlog.fuzzyfind.prefs.OpenerSettings;
import org.eclipse.core.commands.Command;
import org.eclipse.core.commands.ExecutionException;
import org.eclipse.core.commands.NotEnabledException;
import org.eclipse.core.commands.NotHandledException;
import org.eclipse.core.commands.IParameter;
import org.eclipse.core.commands.ParameterizedCommand;
import org.eclipse.core.commands.Parameterization;
import org.eclipse.core.commands.common.NotDefinedException;
import org.eclipse.swt.dnd.Clipboard;
import org.eclipse.swt.dnd.TextTransfer;
import org.eclipse.swt.dnd.Transfer;
import org.eclipse.swt.widgets.Display;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.IWorkbenchWindow;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.commands.ICommandService;
import org.eclipse.ui.handlers.IHandlerService;

/** Workbench wiring (command service, handler service, page, clipboard) for {@link ConfiguredCommandOpener}. */
public final class WorkbenchOpenerSupport {
	private WorkbenchOpenerSupport() {
	}

	public static ConfiguredCommandOpener createOpener() {
		return new ConfiguredCommandOpener(OpenerSettings::load, WorkbenchOpenerSupport::runCommand,
				WorkbenchOpenerSupport::showView, WorkbenchOpenerSupport::copyToClipboard);
	}

	/** Copies text to the system clipboard; throws RuntimeException if that is not possible. */
	public static void copyToClipboard(String text) {
		Display d = Display.getCurrent();
		if (d == null) {
			d = Display.getDefault();
		}
		Clipboard cb = new Clipboard(d);
		try {
			cb.setContents(new Object[] { text }, new Transfer[] { TextTransfer.getInstance() });
		} finally {
			cb.dispose();
		}
	}

	private static void showView(String viewId) throws Exception { // NOSONAR
		IWorkbenchWindow w = PlatformUI.getWorkbench().getActiveWorkbenchWindow();
		IWorkbenchPage p = w == null ? null : w.getActivePage();
		if (p == null) {
			throw new IllegalStateException("no active workbench page"); //$NON-NLS-1$
		}
		p.showView(viewId);
	}

	private static void runCommand(String commandId, String parameterId, String value) throws NotDefinedException,
			NotEnabledException, NotHandledException, ExecutionException, ConfiguredCommandOpener.UnknownParameterException {
		ICommandService cs = PlatformUI.getWorkbench().getService(ICommandService.class);
		IHandlerService hs = PlatformUI.getWorkbench().getService(IHandlerService.class);
		if (cs == null || hs == null) {
			throw new IllegalStateException("command or handler service unavailable"); //$NON-NLS-1$
		}
		Command cmd = cs.getCommand(commandId);
		if (!cmd.isDefined()) {
			throw new NotDefinedException("command " + commandId + " is not defined"); //$NON-NLS-1$ //$NON-NLS-2$
		}
		ParameterizedCommand pc;
		if (parameterId == null || parameterId.isEmpty()) {
			pc = new ParameterizedCommand(cmd, null);
		} else {
			IParameter p = cmd.getParameter(parameterId);
			if (p == null) {
				throw new ConfiguredCommandOpener.UnknownParameterException(
						"Declared parameters: " + declared(cmd) + "."); //$NON-NLS-1$ //$NON-NLS-2$
			}
			pc = new ParameterizedCommand(cmd, new Parameterization[] { new Parameterization(p, value) });
		}
		hs.executeCommand(pc, null);
	}

	private static String declared(Command cmd) {
		try {
			IParameter[] ps = cmd.getParameters();
			if (ps == null || ps.length == 0) {
				return "none"; //$NON-NLS-1$
			}
			StringBuilder sb = new StringBuilder();
			for (IParameter p : ps) {
				sb.append(sb.length() == 0 ? "" : ", ").append(p.getId()); //$NON-NLS-1$ //$NON-NLS-2$
			}
			return sb.toString();
		} catch (NotDefinedException e) {
			return String.valueOf(Collections.emptyList());
		}
	}
}
