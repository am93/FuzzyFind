package org.brlog.fuzzyfind.connector;

import java.util.Objects;

/**
 * Failure while talking to an Integration Server. The message is always passed through
 * {@link CredentialScrubber}. The cause is kept for diagnostics only: do not log its message or stack trace verbatim
 * (HTTP clients may embed URLs with user info); log {@link #getMessage()} and {@link #kind()} instead.
 */
public class ConnectorException extends Exception {
	private static final long serialVersionUID = 1L;

	/** Classification used by the UI and by the scan to decide whether to retry or abort. */
	public enum ErrorKind {
		/** 401 / bad credentials. Abort the scan, ask the user. */
		AUTH,
		/** 403 / service not allowed for this user. Skip the package or node. */
		FORBIDDEN,
		/** Connect or read timeout. */
		TIMEOUT,
		/** Certificate / handshake problem. Never silently fall back to plain HTTP or trust-all. */
		TLS,
		/** DNS, refused connection, reset. */
		NETWORK,
		/** Unexpected status or malformed response. */
		PROTOCOL,
		/** Operation not allowed by {@link ReadOnlyServiceAllowlist} or not supported by this server version. */
		UNSUPPORTED
	}

	private final ErrorKind kind;

	/** The message is scrubbed here. */
	public ConnectorException(ErrorKind kind, String message) {
		super(CredentialScrubber.scrub(message));
		this.kind = Objects.requireNonNull(kind, "kind");
	}

	public ConnectorException(ErrorKind kind, String message, Throwable cause) {
		super(CredentialScrubber.scrub(message), cause);
		this.kind = Objects.requireNonNull(kind, "kind");
	}

	public ErrorKind kind() {
		return kind;
	}
}
