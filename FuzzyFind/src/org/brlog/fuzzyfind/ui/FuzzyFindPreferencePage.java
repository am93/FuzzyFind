package org.brlog.fuzzyfind.ui;

import java.util.List;

import org.brlog.fuzzyfind.Activator;
import org.brlog.fuzzyfind.model.ArtifactType;
import org.brlog.fuzzyfind.prefs.GeneralSettings;
import org.eclipse.core.runtime.preferences.IEclipsePreferences;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.eclipse.jface.preference.PreferencePage;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Spinner;
import org.eclipse.ui.IWorkbench;
import org.eclipse.ui.IWorkbenchPreferencePage;
import org.osgi.service.prefs.BackingStoreException;

/** Preferences > FuzzyFind (General): search behaviour and scan options. Servers and cache are sub pages. */
public class FuzzyFindPreferencePage extends PreferencePage implements IWorkbenchPreferencePage {
	private Spinner limit;
	private Spinner debounce;
	private Combo typeFilter;
	private List<ArtifactType> types;
	private Button showDescription;
	private Button highlight;
	private Spinner parallel;
	private Spinner connectTimeout;
	private Spinner readTimeout;

	@Override
	public void init(IWorkbench workbench) {
		setDescription("Search and scan options. Server connections are configured on the Servers page."); //$NON-NLS-1$
	}

	@Override
	protected Control createContents(Composite parent) {
		Composite c = new Composite(parent, SWT.NONE);
		c.setLayout(new GridLayout(2, false));
		GeneralSettings s = GeneralSettings.load();

		limit = spinner(c, "Result limit:", s.resultLimit(), 1, 10_000); //$NON-NLS-1$
		debounce = spinner(c, "Search delay after typing (ms):", s.debounceMs(), 0, 2_000); //$NON-NLS-1$
		new Label(c, SWT.NONE).setText("Default type filter:"); //$NON-NLS-1$
		typeFilter = new Combo(c, SWT.READ_ONLY);
		typeFilter.add("All types"); //$NON-NLS-1$
		types = new java.util.ArrayList<>(ArtifactType.values());
		types.removeIf(t -> !org.brlog.fuzzyfind.ui.model.ItemFilter.isItemType(t)); // folders are not items
		int sel = 0;
		for (int i = 0; i < types.size(); i++) {
			typeFilter.add(types.get(i).displayName());
			if (types.get(i).id().equals(s.defaultTypeFilter())) {
				sel = i + 1;
			}
		}
		typeFilter.select(sel);
		showDescription = check(c, "Show the Description column", s.showDescription()); //$NON-NLS-1$
		highlight = check(c, "Highlight matching characters", s.highlight()); //$NON-NLS-1$

		Label sep = new Label(c, SWT.SEPARATOR | SWT.HORIZONTAL);
		sep.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false, 2, 1));
		parallel = spinner(c, "Max parallel scan requests:", s.maxParallelRequests(), 1, 8); //$NON-NLS-1$
		connectTimeout = spinner(c, "Default connect timeout for new servers (s):", s.connectTimeoutSec(), 1, 3600); //$NON-NLS-1$
		readTimeout = spinner(c, "Default read timeout for new servers (s):", s.readTimeoutSec(), 1, 3600); //$NON-NLS-1$
		Label note = new Label(c, SWT.WRAP);
		note.setText("Timeouts of existing servers are edited per server. Scans only ever read from the server."); //$NON-NLS-1$
		note.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false, 2, 1));
		return c;
	}

	private static Spinner spinner(Composite c, String label, int value, int min, int max) {
		new Label(c, SWT.NONE).setText(label);
		Spinner sp = new Spinner(c, SWT.BORDER);
		sp.setMinimum(min);
		sp.setMaximum(max);
		sp.setSelection(value);
		return sp;
	}

	private static Button check(Composite c, String label, boolean value) {
		Button b = new Button(c, SWT.CHECK);
		b.setText(label);
		b.setSelection(value);
		b.setLayoutData(new GridData(SWT.LEFT, SWT.CENTER, false, false, 2, 1));
		return b;
	}

	@Override
	protected void performDefaults() {
		GeneralSettings d = GeneralSettings.defaults();
		limit.setSelection(d.resultLimit());
		debounce.setSelection(d.debounceMs());
		typeFilter.select(0);
		showDescription.setSelection(d.showDescription());
		highlight.setSelection(d.highlight());
		parallel.setSelection(d.maxParallelRequests());
		connectTimeout.setSelection(d.connectTimeoutSec());
		readTimeout.setSelection(d.readTimeoutSec());
		super.performDefaults();
	}

	@Override
	public boolean performOk() {
		IEclipsePreferences n = InstanceScope.INSTANCE.getNode(Activator.PLUGIN_ID);
		n.putInt(GeneralSettings.RESULT_LIMIT, limit.getSelection());
		n.putInt(GeneralSettings.DEBOUNCE_MS, debounce.getSelection());
		int i = typeFilter.getSelectionIndex();
		n.put(GeneralSettings.DEFAULT_TYPE_FILTER, i <= 0 ? "" : types.get(i - 1).id()); //$NON-NLS-1$
		n.putBoolean(GeneralSettings.SHOW_DESCRIPTION, showDescription.getSelection());
		n.putBoolean(GeneralSettings.HIGHLIGHT, highlight.getSelection());
		n.putInt(GeneralSettings.MAX_PARALLEL, parallel.getSelection());
		n.putInt(GeneralSettings.CONNECT_TIMEOUT_SEC, connectTimeout.getSelection());
		n.putInt(GeneralSettings.READ_TIMEOUT_SEC, readTimeout.getSelection());
		try {
			n.flush();
		} catch (BackingStoreException e) {
			Activator.logWarning("Could not save preferences", e); //$NON-NLS-1$
			return false;
		}
		return true;
	}
}
