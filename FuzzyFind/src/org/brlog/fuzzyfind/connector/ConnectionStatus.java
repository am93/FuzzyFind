package org.brlog.fuzzyfind.connector;

import java.util.Objects;

/** Immutable result of {@link IsConnector#testConnection()}. */
public final class ConnectionStatus {
	private final boolean ok;
	private final ConnectorException.ErrorKind errorKind;
	private final String serverInfo;
	private final String message;
	private final long latencyMillis;

	private ConnectionStatus(boolean ok, ConnectorException.ErrorKind errorKind, String serverInfo, String message,
			long latencyMillis) {
		this.ok = ok;
		this.errorKind = errorKind;
		this.serverInfo = serverInfo == null ? "" : serverInfo;
		this.message = CredentialScrubber.scrub(message == null ? "" : message);
		this.latencyMillis = Math.max(0, latencyMillis);
	}

	/** @param serverInfo free text such as the server version; may be null */
	public static ConnectionStatus ok(String serverInfo, long latencyMillis) {
		return new ConnectionStatus(true, null, serverInfo, "OK", latencyMillis);
	}

	public static ConnectionStatus failed(ConnectorException.ErrorKind kind, String message, long latencyMillis) {
		return new ConnectionStatus(false, Objects.requireNonNull(kind, "kind"), "", message, latencyMillis);
	}

	public boolean isOk() {
		return ok;
	}

	/** Null when {@link #isOk()}. */
	public ConnectorException.ErrorKind errorKind() {
		return errorKind;
	}

	/** Server version or similar; empty if unknown. */
	public String serverInfo() {
		return serverInfo;
	}

	/** Scrubbed, human readable. */
	public String message() {
		return message;
	}

	public long latencyMillis() {
		return latencyMillis;
	}

	@Override
	public String toString() {
		return ok ? "ConnectionStatus[ok " + latencyMillis + "ms]" : "ConnectionStatus[" + errorKind + ": " + message + "]";
	}
}
