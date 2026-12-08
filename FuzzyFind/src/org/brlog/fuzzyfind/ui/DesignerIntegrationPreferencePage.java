package org.brlog.fuzzyfind.ui;

import org.brlog.fuzzyfind.Activator;
import org.brlog.fuzzyfind.prefs.OpenerSettings;
import org.eclipse.core.runtime.preferences.IEclipsePreferences;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.eclipse.jface.preference.PreferencePage;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Text;
import org.eclipse.ui.IWorkbench;
import org.eclipse.ui.IWorkbenchPreferencePage;
import org.osgi.service.prefs.BackingStoreException;

/**
 * Preferences > FuzzyFind > Designer integration: optional command that "Open in Designer" runs. The ids must come from
 * the installed Designer (see the Designer integration report); nothing is pre-filled or verified.
 */
public class DesignerIntegrationPreferencePage extends PreferencePage implements IWorkbenchPreferencePage {
	private Text command;
	private Text parameter;
	private Text view;

	@Override
	public void init(IWorkbench workbench) {
		setDescription("Optional: run an Eclipse command to open the selected element. Leave empty to disable. "
				+ "NOT verified against a real webMethods Designer: take the ids from the view menu action "
				+ "\"Copy Designer integration report\" run inside Designer."); //$NON-NLS-1$
	}

	@Override
	protected Control createContents(Composite parent) {
		Composite c = new Composite(parent, SWT.NONE);
		c.setLayout(new GridLayout(2, false));
		OpenerSettings s = OpenerSettings.load();
		command = field(c, "Command id:", s.commandId(), "Id of the command to run, e.g. taken from the report. Empty = no command."); //$NON-NLS-1$ //$NON-NLS-2$
		parameter = field(c, "Parameter id (qualified name):", s.parameterId(), //$NON-NLS-1$
				"Id of the command parameter that receives the qualified name 'ns.sub:name'. Empty = run without parameters."); //$NON-NLS-1$
		view = field(c, "View id to show first (optional):", s.viewId(), "Shown with IWorkbenchPage.showView before the command runs."); //$NON-NLS-1$ //$NON-NLS-2$
		Label note = new Label(c, SWT.WRAP);
		note.setText("The qualified name is copied to the clipboard whenever Open in Designer runs, as a fallback."); //$NON-NLS-1$
		note.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false, 2, 1));
		Runnable validate = this::validate;
		command.addListener(SWT.Modify, e -> validate.run());
		parameter.addListener(SWT.Modify, e -> validate.run());
		view.addListener(SWT.Modify, e -> validate.run());
		validate();
		return c;
	}

	private static Text field(Composite c, String label, String value, String tip) {
		new Label(c, SWT.NONE).setText(label);
		Text t = new Text(c, SWT.BORDER);
		t.setText(value);
		t.setToolTipText(tip);
		GridData gd = new GridData(SWT.FILL, SWT.CENTER, true, false);
		gd.widthHint = 360;
		t.setLayoutData(gd);
		return t;
	}

	private void validate() {
		String err = null;
		for (Text t : new Text[] { command, parameter, view }) {
			String e = OpenerSettings.validateId(t.getText().trim());
			if (e != null) {
				err = "Id " + e; //$NON-NLS-1$
			}
		}
		if (err == null && command.getText().trim().isEmpty() && !parameter.getText().trim().isEmpty()) {
			setMessage("A parameter id has no effect without a command id.", WARNING); //$NON-NLS-1$
		} else {
			setMessage(null, NONE);
		}
		setErrorMessage(err);
		setValid(err == null);
	}

	@Override
	protected void performDefaults() {
		command.setText(""); //$NON-NLS-1$
		parameter.setText(""); //$NON-NLS-1$
		view.setText(""); //$NON-NLS-1$
		super.performDefaults();
	}

	@Override
	public boolean performOk() {
		IEclipsePreferences n = InstanceScope.INSTANCE.getNode(Activator.PLUGIN_ID);
		n.put(OpenerSettings.COMMAND_ID, command.getText().trim());
		n.put(OpenerSettings.PARAMETER_ID, parameter.getText().trim());
		n.put(OpenerSettings.VIEW_ID, view.getText().trim());
		try {
			n.flush();
		} catch (BackingStoreException e) {
			Activator.logWarning("Could not save preferences", e); //$NON-NLS-1$
			return false;
		}
		return true;
	}
}
