package org.brlog.fuzzyfind.ui;

import java.util.function.Consumer;

import org.brlog.fuzzyfind.Activator;
import org.brlog.fuzzyfind.FuzzyFindServices;
import org.brlog.fuzzyfind.connector.ConnectionStatus;
import org.brlog.fuzzyfind.connector.ConnectorException;
import org.brlog.fuzzyfind.connector.CredentialsProvider;
import org.brlog.fuzzyfind.connector.IsConnector;
import org.brlog.fuzzyfind.connector.IsConnectorFactory;
import org.brlog.fuzzyfind.model.ServerProfile;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Status;
import org.eclipse.core.runtime.jobs.Job;
import org.eclipse.swt.widgets.Display;

/** Runs {@link IsConnector#testConnection()} in a background job and reports the (credential-free) result on the UI thread. */
final class ConnectionTester {
	private ConnectionTester() {
	}

	/**
	 * @param onResult called on the UI thread with the scrubbed status; never null
	 * @return false (and calls nothing) if the connector module is not wired
	 */
	static boolean test(ServerProfile profile, CredentialsProvider credentials, Display display,
			Consumer<ConnectionStatus> onResult) {
		IsConnectorFactory factory = FuzzyFindServices.get().connectorFactory().orElse(null);
		if (factory == null) {
			return false;
		}
		Job job = new Job("FuzzyFind: test connection") { //$NON-NLS-1$
			@Override
			protected IStatus run(IProgressMonitor monitor) {
				ConnectionStatus result;
				try (IsConnector c = factory.create(profile, credentials)) {
					result = c.testConnection();
				} catch (RuntimeException e) {
					Activator.logWarning("Connection test failed", e); //$NON-NLS-1$
					result = ConnectionStatus.failed(ConnectorException.ErrorKind.PROTOCOL,
							"Unexpected error: " + e.getClass().getSimpleName(), 0); //$NON-NLS-1$
				}
				final ConnectionStatus fin = result;
				if (!display.isDisposed()) {
					display.asyncExec(() -> onResult.accept(fin));
				}
				return Status.OK_STATUS;
			}
		};
		job.setSystem(true);
		job.schedule();
		return true;
	}

	/** Human readable one-liner, no credentials. */
	static String describe(ConnectionStatus s) {
		if (s.isOk()) {
			String info = s.serverInfo().isEmpty() ? "" : " (" + s.serverInfo() + ")"; //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
			return "Connection OK" + info + ", " + s.latencyMillis() + " ms"; //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		}
		return "Connection failed (" + s.errorKind() + "): " + s.message(); //$NON-NLS-1$ //$NON-NLS-2$
	}
}
