package org.brlog.fuzzyfind.ui;

import org.brlog.fuzzyfind.Activator;
import org.brlog.fuzzyfind.FuzzyFindServices;
import org.brlog.fuzzyfind.model.ServerProfile;
import org.brlog.fuzzyfind.security.SecretStoreException;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.preference.PreferencePage;
import org.eclipse.jface.viewers.ArrayContentProvider;
import org.eclipse.jface.viewers.ColumnLabelProvider;
import org.eclipse.jface.viewers.IStructuredSelection;
import org.eclipse.jface.viewers.TableViewer;
import org.eclipse.jface.viewers.TableViewerColumn;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Label;
import org.eclipse.ui.IWorkbench;
import org.eclipse.ui.IWorkbenchPreferencePage;

/** Preferences > FuzzyFind > Servers. Changes are saved immediately by the dialogs (profiles are not "applied"). */
public class ServersPreferencePage extends PreferencePage implements IWorkbenchPreferencePage {
	private TableViewer viewer;
	private Button edit;
	private Button remove;
	private Label message;

	@Override
	public void init(IWorkbench workbench) {
		noDefaultAndApplyButton();
		setDescription("Integration Server connections. Passwords are kept in Eclipse secure storage."); //$NON-NLS-1$
	}

	@Override
	protected Control createContents(Composite parent) {
		Composite c = new Composite(parent, SWT.NONE);
		c.setLayout(new GridLayout(2, false));
		viewer = new TableViewer(c, SWT.BORDER | SWT.FULL_SELECTION | SWT.SINGLE);
		viewer.getTable().setHeaderVisible(true);
		viewer.getTable().setLinesVisible(true);
		GridData gd = new GridData(SWT.FILL, SWT.FILL, true, true);
		gd.heightHint = 180;
		viewer.getTable().setLayoutData(gd);
		column("Name", 140, p -> p.name()); //$NON-NLS-1$
		column("URL", 200, p -> p.baseUrl()); //$NON-NLS-1$
		column("User", 100, p -> p.username()); //$NON-NLS-1$
		column("Password", 90, p -> passwordText(p)); //$NON-NLS-1$
		viewer.setContentProvider(ArrayContentProvider.getInstance());

		Composite buttons = new Composite(c, SWT.NONE);
		buttons.setLayout(new GridLayout(1, true));
		buttons.setLayoutData(new GridData(SWT.FILL, SWT.TOP, false, false));
		Button add = button(buttons, "Add..."); //$NON-NLS-1$
		edit = button(buttons, "Edit..."); //$NON-NLS-1$
		remove = button(buttons, "Remove"); //$NON-NLS-1$
		add.addListener(SWT.Selection, e -> add());
		edit.addListener(SWT.Selection, e -> edit());
		remove.addListener(SWT.Selection, e -> remove());
		viewer.addSelectionChangedListener(e -> updateButtons());
		viewer.addDoubleClickListener(e -> edit());

		message = new Label(c, SWT.WRAP);
		message.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false, 2, 1));
		refresh();
		return c;
	}

	private interface Text {
		String get(ServerProfile p);
	}

	private void column(String title, int width, Text t) {
		TableViewerColumn col = new TableViewerColumn(viewer, SWT.NONE);
		col.getColumn().setText(title);
		col.getColumn().setWidth(width);
		col.setLabelProvider(new ColumnLabelProvider() {
			@Override
			public String getText(Object element) {
				return t.get((ServerProfile) element);
			}
		});
	}

	private static String passwordText(ServerProfile p) {
		try {
			return FuzzyFindServices.get().credentials().hasPassword(p.id()) ? "stored" : "none"; //$NON-NLS-1$ //$NON-NLS-2$
		} catch (SecretStoreException | RuntimeException e) {
			return "unavailable"; //$NON-NLS-1$
		}
	}

	private static Button button(Composite parent, String text) {
		Button b = new Button(parent, SWT.PUSH);
		b.setText(text);
		b.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
		return b;
	}

	private void refresh() {
		viewer.setInput(FuzzyFindServices.get().profiles().list());
		updateButtons();
	}

	private ServerProfile selected() {
		IStructuredSelection s = viewer.getStructuredSelection();
		return s.isEmpty() ? null : (ServerProfile) s.getFirstElement();
	}

	private void updateButtons() {
		boolean has = selected() != null;
		edit.setEnabled(has);
		remove.setEnabled(has);
	}

	private void add() {
		ProfileDialog d = new ProfileDialog(getShell(), null);
		if (d.open() == ProfileDialog.OK) {
			refresh();
		}
	}

	private void edit() {
		ServerProfile p = selected();
		if (p == null) {
			return;
		}
		ProfileDialog d = new ProfileDialog(getShell(), p);
		if (d.open() == ProfileDialog.OK) {
			refresh();
		}
	}

	private void remove() {
		ServerProfile p = selected();
		if (p == null) {
			return;
		}
		if (!MessageDialog.openConfirm(getShell(), "Remove server", //$NON-NLS-1$
				"Remove \"" + p.name() + "\", its stored password and its cached index?")) { //$NON-NLS-1$ //$NON-NLS-2$
			return;
		}
		final String id = p.id();
		final String name = p.name();
		final Display display = getShell().getDisplay();
		remove.setEnabled(false);
		message.setText("Removing \"" + name + "\"..."); //$NON-NLS-1$ //$NON-NLS-2$
		message.getParent().layout();
		// Background job: cancels the running scan and waits, then deletes password, cache and finally the profile.
		// The first failure aborts with the profile still listed so that the removal can simply be retried.
		Job job = new Job("FuzzyFind: remove server") { //$NON-NLS-1$
			@Override
			protected IStatus run(IProgressMonitor monitor) {
				String problem = null;
				try {
					FuzzyFindServices.get().removeProfile(id);
				} catch (SecretStoreException e) {
					problem = "The stored password could not be removed, so nothing was deleted: " + e.getMessage() //$NON-NLS-1$
							+ " Try again when secure storage is available."; //$NON-NLS-1$
				} catch (java.io.IOException e) {
					Activator.logWarning("Could not remove server", e); //$NON-NLS-1$
					problem = "The server was not removed (its password was deleted): " + e.getMessage() //$NON-NLS-1$
							+ " Remove it again to retry."; //$NON-NLS-1$
				} catch (RuntimeException e) {
					Activator.logWarning("Could not remove server", e); //$NON-NLS-1$
					problem = "The server could not be removed: " + e.getMessage() + " Remove it again to retry."; //$NON-NLS-1$ //$NON-NLS-2$
				}
				final String text = problem == null ? "" : problem; //$NON-NLS-1$
				if (!display.isDisposed()) {
					display.asyncExec(() -> {
						if (message.isDisposed()) {
							return;
						}
						message.setText(text);
						message.getParent().layout();
						refresh();
					});
				}
				return Status.OK_STATUS;
			}
		};
		job.setUser(false);
		job.schedule();
	}
}
