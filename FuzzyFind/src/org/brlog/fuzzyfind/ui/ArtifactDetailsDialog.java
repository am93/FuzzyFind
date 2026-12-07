package org.brlog.fuzzyfind.ui;

import java.time.ZoneId;

import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.ui.model.ArtifactFormat;
import org.eclipse.jface.dialogs.Dialog;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Text;

/** Read-only listing of all indexed metadata of one artifact. */
final class ArtifactDetailsDialog extends Dialog {
	private final ArtifactRecord record;

	ArtifactDetailsDialog(Shell parent, ArtifactRecord record) {
		super(parent);
		this.record = record;
		setShellStyle(getShellStyle() | SWT.RESIZE);
	}

	@Override
	protected void configureShell(Shell shell) {
		super.configureShell(shell);
		shell.setText("Details: " + record.displayName()); //$NON-NLS-1$
	}

	@Override
	protected Control createDialogArea(Composite parent) {
		Composite area = (Composite) super.createDialogArea(parent);
		Text t = new Text(area, SWT.BORDER | SWT.MULTI | SWT.READ_ONLY | SWT.WRAP | SWT.V_SCROLL);
		GridData gd = new GridData(SWT.FILL, SWT.FILL, true, true);
		gd.widthHint = 520;
		gd.heightHint = 260;
		t.setLayoutData(gd);
		t.setText(ArtifactFormat.detailsText(record, ZoneId.systemDefault()));
		return area;
	}

	@Override
	protected void createButtonsForButtonBar(Composite parent) {
		createButton(parent, org.eclipse.jface.dialogs.IDialogConstants.OK_ID,
				org.eclipse.jface.dialogs.IDialogConstants.CLOSE_LABEL, true);
	}
}
