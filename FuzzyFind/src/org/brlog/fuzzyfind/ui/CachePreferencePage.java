package org.brlog.fuzzyfind.ui;

import java.io.IOException;

import org.brlog.fuzzyfind.Activator;
import org.brlog.fuzzyfind.FuzzyFindServices;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.jface.dialogs.MessageDialog;
import org.eclipse.jface.preference.PreferencePage;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Text;
import org.eclipse.ui.IWorkbench;
import org.eclipse.ui.IWorkbenchPreferencePage;

/** Preferences > FuzzyFind > Cache: read-only location plus Clear cache. */
public class CachePreferencePage extends PreferencePage implements IWorkbenchPreferencePage {
	private Label status;

	@Override
	public void init(IWorkbench workbench) {
		noDefaultAndApplyButton();
		setDescription("The index cache holds server metadata only (no passwords) and can be rebuilt by rescanning."); //$NON-NLS-1$
	}

	@Override
	protected Control createContents(Composite parent) {
		Composite c = new Composite(parent, SWT.NONE);
		c.setLayout(new GridLayout(2, false));
		new Label(c, SWT.NONE).setText("Cache location:"); //$NON-NLS-1$
		Text loc = new Text(c, SWT.BORDER | SWT.READ_ONLY);
		loc.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
		try {
			loc.setText(FuzzyFindServices.get().cacheLocator().root().toString());
		} catch (RuntimeException e) {
			loc.setText("(unavailable)"); //$NON-NLS-1$
		}
		Button clear = new Button(c, SWT.PUSH);
		clear.setText("Clear cache..."); //$NON-NLS-1$
		clear.addListener(SWT.Selection, e -> clearCache());
		status = new Label(c, SWT.WRAP);
		status.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
		return c;
	}

	private void clearCache() {
		if (!MessageDialog.openConfirm(getShell(), "Clear cache", //$NON-NLS-1$
				"Delete the cached index of all servers? Search is empty until you rescan.")) { //$NON-NLS-1$
			return;
		}
		status.setText("Clearing the cache..."); //$NON-NLS-1$
		status.getParent().layout();
		final Display display = getShell().getDisplay();
		// Runs in a job: it cancels running scans and waits for them. Open FuzzyFind views are notified by the
		// services (cache listener) and drop their in-memory index.
		Job job = new Job("FuzzyFind: clear cache") { //$NON-NLS-1$
			@Override
			protected IStatus run(IProgressMonitor monitor) {
				String text;
				try {
					FuzzyFindServices.get().clearCache(null);
					text = "Cache cleared."; //$NON-NLS-1$
				} catch (IOException | RuntimeException e) {
					Activator.logWarning("Could not clear cache", e); //$NON-NLS-1$
					text = "Could not clear the cache completely: " + e.getClass().getSimpleName(); //$NON-NLS-1$
				}
				final String fin = text;
				if (!display.isDisposed()) {
					display.asyncExec(() -> {
						if (!status.isDisposed()) {
							status.setText(fin);
							status.getParent().layout();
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
