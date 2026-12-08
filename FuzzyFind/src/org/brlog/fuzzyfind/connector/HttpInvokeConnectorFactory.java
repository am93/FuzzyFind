package org.brlog.fuzzyfind.connector;

import org.brlog.fuzzyfind.model.ServerProfile;

/** Creates {@link HttpInvokeConnector}s (read-only access over the IS {@code /invoke} HTTP interface). */
public final class HttpInvokeConnectorFactory implements IsConnectorFactory {
	public HttpInvokeConnectorFactory() {
		// public no-arg constructor for service/extension instantiation
	}

	@Override
	public IsConnector create(ServerProfile profile, CredentialsProvider credentials) {
		return new HttpInvokeConnector(profile, credentials);
	}

	@Override
	public IsConnector create(ServerProfile profile, CredentialsProvider credentials, ScanTrace trace) {
		HttpInvokeConnector c = new HttpInvokeConnector(profile, credentials);
		c.setTrace(trace);
		return c;
	}
}
