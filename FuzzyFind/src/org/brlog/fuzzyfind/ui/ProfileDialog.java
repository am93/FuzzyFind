package org.brlog.fuzzyfind.ui;

import java.util.Arrays;
import java.util.List;

import org.brlog.fuzzyfind.Activator;
import org.brlog.fuzzyfind.FuzzyFindServices;
import org.brlog.fuzzyfind.model.ServerProfile;
import org.brlog.fuzzyfind.prefs.GeneralSettings;
import org.brlog.fuzzyfind.prefs.ProfileCodec;
import org.brlog.fuzzyfind.prefs.ProfileValidator;
import org.brlog.fuzzyfind.security.SecretStoreException;
import org.eclipse.jface.dialogs.IMessageProvider;
import org.eclipse.jface.dialogs.TitleAreaDialog;
import org.eclipse.swt.SWT;
import org.eclipse.swt.layout.GridData;
import org.eclipse.swt.layout.GridLayout;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Combo;
import org.eclipse.swt.widgets.Composite;
import org.eclipse.swt.widgets.Control;
import org.eclipse.swt.widgets.Label;
import org.eclipse.swt.widgets.Shell;
import org.eclipse.swt.widgets.Text;

/** Add / edit a server profile. The password goes to secure storage only; it is never shown, logged or put in the profile. */
final class ProfileDialog extends TitleAreaDialog {
	private final ServerProfile existing; // null when adding
	private ServerProfile result;

	private Text name;
	private Combo protocol;
	private Text host;
	private Text port;
	private Text user;
	private Text password;
	private Button clearPassword;
	private Text connectTimeout;
	private Text readTimeout;
	private Text excluded;
	private Label testResult;
	private Button testButton;
	private boolean passwordStored;
	private boolean storageProblem;

	ProfileDialog(Shell parent, ServerProfile existing) {
		super(parent);
		this.existing = existing;
	}

	ServerProfile result() {
		return result;
	}

	@Override
	protected void configureShell(Shell shell) {
		super.configureShell(shell);
		shell.setText(existing == null ? "Add server" : "Edit server"); //$NON-NLS-1$ //$NON-NLS-2$
	}

	@Override
	protected Control createDialogArea(Composite parent) {
		Composite area = (Composite) super.createDialogArea(parent);
		setTitle(existing == null ? "New Integration Server" : "Edit Integration Server"); //$NON-NLS-1$ //$NON-NLS-2$
		Composite c = new Composite(area, SWT.NONE);
		c.setLayoutData(new GridData(SWT.FILL, SWT.FILL, true, true));
		c.setLayout(new GridLayout(2, false));

		GeneralSettings gs = GeneralSettings.load();
		name = text(c, "Name:", existing == null ? "" : existing.name(), SWT.NONE); //$NON-NLS-1$ //$NON-NLS-2$
		new Label(c, SWT.NONE).setText("Protocol:"); //$NON-NLS-1$
		protocol = new Combo(c, SWT.READ_ONLY);
		protocol.setItems("https", "http"); //$NON-NLS-1$ //$NON-NLS-2$
		protocol.select(existing != null && existing.protocol() == ServerProfile.Protocol.HTTP ? 1 : 0);
		host = text(c, "Host:", existing == null ? "" : existing.host(), SWT.NONE); //$NON-NLS-1$ //$NON-NLS-2$
		port = text(c, "Port:", existing == null ? Integer.toString(ServerProfile.Protocol.HTTPS.defaultPort())
				: Integer.toString(existing.port()), SWT.NONE);
		user = text(c, "User:", existing == null ? "" : existing.username(), SWT.NONE); //$NON-NLS-1$ //$NON-NLS-2$
		password = text(c, "Password:", "", SWT.PASSWORD); //$NON-NLS-1$ //$NON-NLS-2$
		password.setMessage("(stored in Eclipse secure storage)"); //$NON-NLS-1$
		new Label(c, SWT.NONE);
		clearPassword = new Button(c, SWT.CHECK);
		clearPassword.setText("Remove the stored password"); //$NON-NLS-1$
		clearPassword.setEnabled(false);
		connectTimeout = text(c, "Connect timeout (s):", existing == null ? Integer.toString(gs.connectTimeoutSec()) //$NON-NLS-1$
				: Integer.toString(existing.connectTimeoutMillis() / 1000), SWT.NONE);
		readTimeout = text(c, "Read timeout (s):", existing == null ? Integer.toString(gs.readTimeoutSec()) //$NON-NLS-1$
				: Integer.toString(existing.readTimeoutMillis() / 1000), SWT.NONE);
		Label l = new Label(c, SWT.NONE);
		l.setText("Excluded packages:"); //$NON-NLS-1$
		l.setLayoutData(new GridData(SWT.LEFT, SWT.TOP, false, false));
		excluded = new Text(c, SWT.BORDER | SWT.MULTI | SWT.WRAP | SWT.V_SCROLL);
		GridData gd = new GridData(SWT.FILL, SWT.FILL, true, true);
		gd.heightHint = 50;
		excluded.setLayoutData(gd);
		excluded.setToolTipText("Package names, separated by comma or new line, that are never scanned."); //$NON-NLS-1$
		if (existing != null) {
			excluded.setText(ProfileCodec.formatPackageList(existing.excludedPackages()));
		}

		testButton = new Button(c, SWT.PUSH);
		testButton.setText("Test connection"); //$NON-NLS-1$
		testButton.addListener(SWT.Selection, e -> runTest());
		testResult = new Label(c, SWT.WRAP);
		testResult.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));

		if (existing != null) {
			try {
				passwordStored = FuzzyFindServices.get().credentials().hasPassword(existing.id());
				password.setMessage(passwordStored ? "(unchanged; a password is stored)" //$NON-NLS-1$
						: "(none stored)"); //$NON-NLS-1$
				clearPassword.setEnabled(passwordStored);
			} catch (SecretStoreException | RuntimeException ex) {
				storageProblem = true;
				password.setMessage("(secure storage unavailable)"); //$NON-NLS-1$
			}
		}
		protocol.addListener(SWT.Selection, e -> {
			if (existing == null || port.getText().equals(Integer.toString(otherDefault()))) {
				port.setText(Integer.toString(selectedProtocol().defaultPort()));
			}
			validate();
		});
		FormModifyListener v = new FormModifyListener();
		for (Text t : Arrays.asList(name, host, port, user, password, connectTimeout, readTimeout)) {
			t.addModifyListener(v);
		}
		return area;
	}

	private int otherDefault() {
		return (selectedProtocol() == ServerProfile.Protocol.HTTPS ? ServerProfile.Protocol.HTTP
				: ServerProfile.Protocol.HTTPS).defaultPort();
	}

	private final class FormModifyListener implements org.eclipse.swt.events.ModifyListener {
		@Override
		public void modifyText(org.eclipse.swt.events.ModifyEvent e) {
			validate();
		}
	}

	private Text text(Composite c, String label, String value, int style) {
		new Label(c, SWT.NONE).setText(label);
		Text t = new Text(c, SWT.BORDER | style);
		t.setText(value);
		t.setLayoutData(new GridData(SWT.FILL, SWT.CENTER, true, false));
		return t;
	}

	@Override
	protected Control createContents(Composite parent) {
		Control c = super.createContents(parent);
		validate();
		return c;
	}

	private ServerProfile.Protocol selectedProtocol() {
		return protocol.getSelectionIndex() == 1 ? ServerProfile.Protocol.HTTP : ServerProfile.Protocol.HTTPS;
	}

	private boolean hasCredentials() {
		return !user.getText().isBlank() || !password.getText().isEmpty() || passwordStored;
	}

	private void validate() {
		if (getButton(OK) == null) {
			return;
		}
		List<ProfileValidator.Issue> issues = ProfileValidator.validate(name.getText(), host.getText(), port.getText(),
				selectedProtocol(), hasCredentials(), connectTimeout.getText(), readTimeout.getText());
		boolean errors = ProfileValidator.hasErrors(issues);
		getButton(OK).setEnabled(!errors);
		testButton.setEnabled(!errors);
		if (issues.isEmpty()) {
			setMessage("", IMessageProvider.NONE); //$NON-NLS-1$
		} else {
			ProfileValidator.Issue first = issues.get(0);
			for (ProfileValidator.Issue i : issues) {
				if (i.severity == ProfileValidator.Severity.ERROR) {
					first = i;
					break;
				}
			}
			setMessage(first.message, first.severity == ProfileValidator.Severity.ERROR ? IMessageProvider.ERROR
					: IMessageProvider.WARNING);
		}
	}

	private ServerProfile buildProfile() {
		ServerProfile.Builder b = existing == null ? ServerProfile.builder() : existing.toBuilder();
		return b.name(name.getText().trim()).protocol(selectedProtocol()).host(host.getText().trim())
				.port(Integer.parseInt(port.getText().trim())).username(user.getText().trim())
				.connectTimeoutMillis(Integer.parseInt(connectTimeout.getText().trim()) * 1000)
				.readTimeoutMillis(Integer.parseInt(readTimeout.getText().trim()) * 1000)
				.excludedPackages(ProfileCodec.parsePackageList(excluded.getText())).build();
	}

	private void runTest() {
		final ServerProfile p;
		try {
			p = buildProfile();
		} catch (RuntimeException e) {
			testResult.setText("Invalid input."); //$NON-NLS-1$
			return;
		}
		final String typed = password.getText();
		final FuzzyFindServices svc = FuzzyFindServices.get();
		org.brlog.fuzzyfind.connector.CredentialsProvider cp = typed.isEmpty() ? svc.credentials()
				: prof -> typed.toCharArray();
		testButton.setEnabled(false);
		testResult.setText("Testing..."); //$NON-NLS-1$
		boolean started = ConnectionTester.test(p, cp, getShell().getDisplay(), status -> {
			if (testResult.isDisposed()) {
				return;
			}
			testResult.setText(ConnectionTester.describe(status));
			testResult.getParent().layout();
			testButton.setEnabled(true);
		});
		if (!started) {
			testResult.setText("Connection testing is not available in this build."); //$NON-NLS-1$
			testButton.setEnabled(true);
		}
	}

	@Override
	protected void okPressed() {
		ServerProfile p;
		try {
			p = buildProfile();
		} catch (RuntimeException e) {
			setErrorMessage("Invalid input."); //$NON-NLS-1$
			return;
		}
		FuzzyFindServices svc = FuzzyFindServices.get();
		try {
			if (clearPassword.getSelection() && password.getText().isEmpty()) {
				svc.credentials().clear(p.id());
			} else if (!password.getText().isEmpty()) {
				char[] pw = password.getText().toCharArray();
				try {
					svc.credentials().savePassword(p.id(), pw);
				} finally {
					Arrays.fill(pw, '\0');
				}
			}
		} catch (SecretStoreException e) {
			// No plaintext fallback: the profile is still saved, the user is told the password was not.
			Activator.logWarning("Password not saved: " + e.getMessage(), null); //$NON-NLS-1$
			setErrorMessage(e.getMessage());
			if (!password.getText().isEmpty()) {
				return; // let the user retry or clear the field
			}
		}
		try {
			svc.profiles().save(p);
		} catch (RuntimeException e) {
			Activator.logError("Could not save server profile", e); //$NON-NLS-1$
			setErrorMessage(e.getMessage());
			return;
		}
		result = p;
		super.okPressed();
	}

	boolean storageProblem() {
		return storageProblem;
	}
}
