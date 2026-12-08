package org.brlog.fuzzyfind.connector;

import org.brlog.fuzzyfind.model.ServerProfile;

/** Creates read-only connectors. The implementation is supplied by the connector module and injected into the scan service. */
public interface IsConnectorFactory {
	/**
	 * @param credentials queried on demand for each authenticated request; never cached by the factory beyond the
	 *                    connector's lifetime
	 */
	IsConnector create(ServerProfile profile, CredentialsProvider credentials);

	/** Same, additionally recording every request into {@code trace} (may be null). Default: no tracing. */
	default IsConnector create(ServerProfile profile, CredentialsProvider credentials, ScanTrace trace) {
		return create(profile, credentials);
	}
}
