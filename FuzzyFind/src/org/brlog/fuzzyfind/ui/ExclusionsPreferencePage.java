package org.brlog.fuzzyfind.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.TreeSet;

import org.brlog.fuzzyfind.Activator;
import org.brlog.fuzzyfind.FuzzyFindServices;
import org.brlog.fuzzyfind.exclusion.ExclusionEntry;
import org.brlog.fuzzyfind.exclusion.ExclusionValidator;
import org.brlog.fuzzyfind.exclusion.PackageExclusions;
import org.brlog.fuzzyfind.index.IndexSnapshot;
import org.brlog.fuzzyfind.index.IndexStore;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.PackageInfo;
import org.brlog.fuzzyfind.model.ServerProfile;
import org.brlog.fuzzyfind.prefs.ExclusionSettings;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.jface.dialogs.IMessageProvider;
import org.eclipse.jface.dialogs.InputDialog;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.preference.PreferencePage;
import org.eclipse.jface.window.Window;
import org.eclipse.swt.SWT;
import org.eclipse.swt.graphics.Color;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Group;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Table;
import org.eclipse.swt.widgets.TableItem;
import org.eclipse.swt.widgets.Text;
import org.eclipse.ui.IWorkbench;
import org.eclipse.ui.IWorkbenchPreferencePage;
import org.osgi.service.prefs.BackingStoreException;

/**
 * Preferences > FuzzyFind > Exclusions: regular expressions; every package whose WHOLE name matches an enabled entry is
 * not scanned and not kept in the cache. Includes a live preview against the LOCAL index (no server calls) and a
 * one-click purge of the cache.
 */
public class ExclusionsPreferencePage extends PreferencePage implements IWorkbenchPreferencePage {
	private final List<ExclusionEntry> entries = new ArrayList<>();
	private Table table;
	private Button edit;
	private Button remove;
	private Button up;
	private Button down;
	private Text testName;
	private Label testResult;
	private Combo profileCombo;
	private List<ServerProfile> profiles = new ArrayList<>();
	private Label summary;
	private Text excludedList;
	private Label warning;
	private Label status;
	private List<String> packageNames = new ArrayList<>();
	private int loadSeq;

	@Override
	public void init(IWorkbench workbench) {
		setDescription("Packages whose name matches any enabled regular expression below are excluded: they are not scanned " //$NON-NLS-1$
				+ "and not kept in the cache. The expression must match the WHOLE package name (like String.matches), " //$NON-NLS-1$
				+ "case-sensitively; add (?i) for a case-insensitive entry. Examples:  Wm.*   .*Test   (?i)^zz.*   " //$NON-NLS-1$
				+ "(Wm.*|Default)"); //$NON-NLS-1$
		entries.addAll(ExclusionSettings.load());
	}

	@Override
	protected Control createContents(Composite parent) {
		Composite c = new Composite(parent, SWT.NONE);
		c.setLayout(new GridLayout(2, false));

		table = new Table(c, SWT.CHECK | SWT.BORDER | SWT.FULL_SELECTION | SWT.SINGLE | SWT.V_SCROLL);
		GridData tgd = new GridData(SWT.FILL, SWT.FILL, true, true);
		tgd.heightHint = 140;
		table.setLayoutData(tgd);
		table.addListener(SWT.Selection, e -> {
			if (e.detail == SWT.CHECK && e.item instanceof TableItem) {
				int i = table.indexOf((TableItem) e.item);
				if (i >= 0) {
					entries.set(i, entries.get(i).withEnabled(((TableItem) e.item).getChecked()));
					refreshPreview();
				}
			}
			updateButtons();
		});
		table.addListener(SWT.MouseDoubleClick, e -> editSelected());

		Composite buttons = new Composite(c, SWT.NONE);
		buttons.setLayout(new GridLayout(1, false));
		buttons.setLayoutData(new GridData(SWT.FILL, SWT.TOP, false, false));
		button(buttons, "Add...", this::addEntry); //$NON-NLS-1$
		edit = button(buttons, "Edit...", this::editSelected); //$NON-NLS-1$
		remove = button(buttons, "Remove", this::removeSelected); //$NON-NLS-1$
		up = button(buttons, "Up", () -> move(-1)); //$NON-NLS-1$
		down = button(buttons, "Down", () -> move(1)); //$NON-NLS-1$

		warning = new Label(c, SWT.WRAP);
		warning.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false, 2, 1));
		Color red = c.getDisplay().getSystemColor(SWT.COLOR_DARK_RED);
		warning.setForeground(red);

		Group test = new Group(c, SWT.NONE);
		test.setText("Test (uses the local index only, no server calls)"); //$NON-NLS-1$
		test.setLayout(new GridLayout(2, false));
		test.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true, 2, 1));
		new Label(test, SWT.NONE).setText("Package name:"); //$NON-NLS-1$
		testName = new Text(test, SWT.BORDER);
		testName.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
		testName.addListener(SWT.Modify, e -> refreshTestResult());
		testResult = new Label(test, SWT.WRAP);
		testResult.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false, 2, 1));
		new Label(test, SWT.NONE).setText("Server index:"); //$NON-NLS-1$
		profileCombo = new Combo(test, SWT.READ_ONLY | SWT.DROP_DOWN);
		profileCombo.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
		profileCombo.addListener(SWT.Selection, e -> loadPackageNames());
		summary = new Label(test, SWT.WRAP);
		summary.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false, 2, 1));
		excludedList = new Text(test, SWT.BORDER | SWT.READ_ONLY | SWT.MULTI | SWT.V_SCROLL);
		GridData lgd = new GridData(SWT.FILL, SWT.FILL, true, true, 2, 1);
		lgd.heightHint = 90;
		excludedList.setLayoutData(lgd);

		Button purge = new Button(c, SWT.PUSH);
		purge.setText("Purge excluded packages from cache now..."); //$NON-NLS-1$
		purge.setToolTipText("Saves the list and removes the artifacts of excluded packages from the cache of every server, without a scan."); //$NON-NLS-1$
		purge.addListener(SWT.Selection, e -> purgeNow());
		status = new Label(c, SWT.WRAP);
		status.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));

		profiles = new ArrayList<>(FuzzyFindServices.get().profiles().list());
		String last = FuzzyFindServices.get().profiles().lastSelectedId().orElse(null);
		int sel = 0;
		for (int i = 0; i < profiles.size(); i++) {
			profileCombo.add(profiles.get(i).name());
			if (profiles.get(i).id().equals(last)) {
				sel = i;
			}
		}
		if (profiles.isEmpty()) {
			profileCombo.add("(no servers configured)"); //$NON-NLS-1$
			profileCombo.setEnabled(false);
		}
		profileCombo.select(sel);
		for (String w : ExclusionSettings.loadWarnings()) {
			setMessage(w, IMessageProvider.WARNING);
		}
		refreshTable();
		loadPackageNames();
		return c;
	}

	private static Button button(Composite parent, String text, Runnable action) {
		Button b = new Button(parent, SWT.PUSH);
		b.setText(text);
		b.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
		b.addListener(SWT.Selection, e -> action.run());
		return b;
	}

	// ---------------------------------------------------------------------------------------------- list editing

	private void refreshTable() {
		int sel = table.getSelectionIndex();
		table.removeAll();
		Color red = table.getDisplay().getSystemColor(SWT.COLOR_DARK_RED);
		for (ExclusionEntry e : entries) {
			TableItem it = new TableItem(table, SWT.NONE);
			it.setText(e.pattern());
			it.setChecked(e.isEnabled());
			Optional<String> bad = ExclusionValidator.validate(e.pattern());
			if (bad.isPresent()) {
				it.setForeground(red);
			}
		}
		if (sel >= 0 && sel < table.getItemCount()) {
			table.setSelection(sel);
		}
		updateButtons();
		refreshPreview();
	}

	private void updateButtons() {
		int i = table.getSelectionIndex();
		edit.setEnabled(i >= 0);
		remove.setEnabled(i >= 0);
		up.setEnabled(i > 0);
		down.setEnabled(i >= 0 && i < entries.size() - 1);
	}

	/** Opens the input dialog; the validator shows the error inline and keeps OK disabled. */
	private Optional<String> ask(String title, String initial) {
		InputDialog d = new InputDialog(getShell(), title,
				"Regular expression for package names (must match the whole name; use (?i) for case-insensitive):", //$NON-NLS-1$
				initial, text -> ExclusionValidator.validate(text).orElse(null));
		if (d.open() != Window.OK) {
			return Optional.empty();
		}
		return Optional.of(d.getValue());
	}

	private void addEntry() {
		ask("Add exclusion pattern", "").ifPresent(p -> { //$NON-NLS-1$ //$NON-NLS-2$
			entries.add(ExclusionEntry.enabled(p));
			refreshTable();
			table.setSelection(entries.size() - 1);
			updateButtons();
		});
	}

	private void editSelected() {
		int i = table.getSelectionIndex();
		if (i < 0) {
			return;
		}
		ask("Edit exclusion pattern", entries.get(i).pattern()).ifPresent(p -> { //$NON-NLS-1$
			entries.set(i, entries.get(i).withPattern(p));
			refreshTable();
		});
	}

	private void removeSelected() {
		int i = table.getSelectionIndex();
		if (i >= 0) {
			entries.remove(i);
			refreshTable();
		}
	}

	private void move(int delta) {
		int i = table.getSelectionIndex();
		int j = i + delta;
		if (i < 0 || j < 0 || j >= entries.size()) {
			return;
		}
		ExclusionEntry e = entries.remove(i);
		entries.add(j, e);
		refreshTable();
		table.setSelection(j);
		updateButtons();
	}

	// ---------------------------------------------------------------------------------------------- preview

	private PackageExclusions currentExclusions() {
		int i = profileCombo.getSelectionIndex();
		ServerProfile p = i >= 0 && i < profiles.size() ? profiles.get(i) : null;
		return PackageExclusions.forProfile(entries, p);
	}

	/** Reads the package names of the selected server's local index in a job (no index I/O on the UI thread). */
	private void loadPackageNames() {
		int i = profileCombo.getSelectionIndex();
		final int seq = ++loadSeq;
		packageNames = new ArrayList<>();
		if (i < 0 || i >= profiles.size()) {
			refreshPreview();
			return;
		}
		final String id = profiles.get(i).id();
		final Display display = getShell().getDisplay();
		summary.setText("Reading the local index..."); //$NON-NLS-1$
		Job job = new Job("FuzzyFind: read package names") { //$NON-NLS-1$
			@Override
			protected IStatus run(IProgressMonitor monitor) {
				TreeSet<String> names = new TreeSet<>();
				Optional<IndexStore> store = FuzzyFindServices.get().indexStore(id);
				if (store.isPresent()) {
					try {
						Optional<IndexSnapshot> snap = store.get().openCurrent();
						if (snap.isPresent()) {
							try (IndexSnapshot s = snap.get()) {
								for (PackageInfo p : s.artifacts().packages()) {
									names.add(p.name());
								}
								for (ArtifactRecord r : s.artifacts()) {
									names.add(r.id().packageName());
								}
							}
						}
					} catch (java.io.IOException | RuntimeException e) {
						Activator.logWarning("Could not read the local index for the exclusion preview", e); //$NON-NLS-1$
					}
				}
				if (!display.isDisposed()) {
					display.asyncExec(() -> {
						if (!summary.isDisposed() && seq == loadSeq) {
							packageNames = new ArrayList<>(names);
							refreshPreview();
						}
					});
				}
				return Status.OK_STATUS;
			}
		};
		job.setSystem(true);
		job.schedule();
	}

	private void refreshPreview() {
		if (summary == null || summary.isDisposed()) {
			return;
		}
		PackageExclusions ex = currentExclusions();
		List<String> hit = new ArrayList<>();
		for (String n : packageNames) {
			if (ex.isExcluded(n)) {
				hit.add(n);
			}
		}
		summary.setText(packageNames.isEmpty()
				? "No local index for the selected server yet: scan it once to see which packages would be excluded." //$NON-NLS-1$
				: "Would exclude " + hit.size() + " of " + packageNames.size() + " packages" //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
						+ " (including the server profile's own exclusion list):"); //$NON-NLS-1$
		StringBuilder sb = new StringBuilder();
		int shown = Math.min(hit.size(), 500);
		for (int i = 0; i < shown; i++) {
			sb.append(hit.get(i)).append(System.lineSeparator());
		}
		if (hit.size() > shown) {
			sb.append("... and ").append(hit.size() - shown).append(" more"); //$NON-NLS-1$ //$NON-NLS-2$
		}
		excludedList.setText(sb.toString());
		refreshTestResult();
		showWarnings(ex);
		summary.getParent().layout();
	}

	private void refreshTestResult() {
		if (testResult == null || testResult.isDisposed()) {
			return;
		}
		String n = testName.getText();
		if (n.isEmpty()) {
			testResult.setText("Type a package name to see which entries match it."); //$NON-NLS-1$
		} else {
			PackageExclusions ex = currentExclusions();
			List<ExclusionEntry> m = ex.matchingEntries(n);
			StringBuilder sb = new StringBuilder();
			if (ex.isExplicitlyExcluded(n)) {
				sb.append("Excluded by the server profile's own list. "); //$NON-NLS-1$
			}
			if (m.isEmpty()) {
				sb.append("No enabled entry matches '").append(n).append("'."); //$NON-NLS-1$ //$NON-NLS-2$
			} else {
				sb.append("Matched by: "); //$NON-NLS-1$
				for (int i = 0; i < m.size(); i++) {
					sb.append(i > 0 ? ", " : "").append(m.get(i).pattern()); //$NON-NLS-1$ //$NON-NLS-2$
				}
			}
			testResult.setText(sb.toString());
			showWarnings(ex);
		}
		testResult.getParent().layout();
	}

	private void showWarnings(PackageExclusions ex) {
		List<String> w = ex.warnings();
		warning.setText(w.isEmpty() ? "" : "Warning: " + String.join("\n", w)); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		((GridData) warning.getLayoutData()).exclude = w.isEmpty();
		warning.setVisible(!w.isEmpty());
		warning.getParent().layout();
		setMessage(w.isEmpty() ? null : w.get(0), w.isEmpty() ? IMessageProvider.NONE : IMessageProvider.WARNING);
	}

	// ---------------------------------------------------------------------------------------------- save / purge

	@Override
	protected void performDefaults() {
		entries.clear();
		refreshTable();
		super.performDefaults();
	}

	@Override
	public boolean performOk() {
		return save();
	}

	private boolean save() {
		try {
			ExclusionSettings.save(entries);
			setErrorMessage(null);
			return true;
		} catch (BackingStoreException | RuntimeException e) {
			Activator.logWarning("Could not save the exclusion list", e); //$NON-NLS-1$
			setErrorMessage("The exclusion list could not be saved."); //$NON-NLS-1$
			return false;
		}
	}

	private void purgeNow() {
		if (!MessageDialog.openConfirm(getShell(), "Purge excluded packages", //$NON-NLS-1$
				"Save the exclusion list and remove the artifacts of all excluded packages from the cache of every server now? " //$NON-NLS-1$
						+ "No server is contacted. The next scan would do the same; a server whose scan is running is skipped.")) { //$NON-NLS-1$
			return;
		}
		if (!save()) {
			return;
		}
		status.setText("Purging..."); //$NON-NLS-1$
		status.getParent().layout();
		final Display display = getShell().getDisplay();
		final List<ExclusionEntry> snapshot = new ArrayList<>(entries);
		Job job = new Job("FuzzyFind: purge excluded packages") { //$NON-NLS-1$
			@Override
			protected IStatus run(IProgressMonitor monitor) {
				String text;
				try {
					text = String.join("\n", FuzzyFindServices.get().purgeExcludedPackages(snapshot)); //$NON-NLS-1$
				} catch (RuntimeException e) {
					Activator.logWarning("Could not purge excluded packages", e); //$NON-NLS-1$
					text = "Could not purge: " + e.getClass().getSimpleName(); //$NON-NLS-1$
				}
				final String fin = text;
				if (!display.isDisposed()) {
					display.asyncExec(() -> {
						if (!status.isDisposed()) {
							status.setText(fin);
							status.getParent().layout();
							loadPackageNames();
						}
					});
				}
				return Status.OK_STATUS;
			}
		};
		job.setUser(false);
		job.schedule();
	}
}
