package org.brlog.fuzzyfind.security;

/**
 * Secure storage is locked, the master password prompt was cancelled or access was denied. The message is safe to
 * show to the user and never contains secrets. No plaintext fallback exists.
 */
public class SecretStoreException extends Exception {
	private static final long serialVersionUID = 1L;

	/** User-readable text for "the secure storage implementation is missing or broken"; no plaintext fallback exists. */
	public static final String UNAVAILABLE = "Secure storage is unavailable in this installation; the password cannot be stored."; //$NON-NLS-1$

	public SecretStoreException(String message) {
		super(message);
	}

	public SecretStoreException(String message, Throwable cause) {
		super(message, cause);
	}
}
