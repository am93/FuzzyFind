package org.brlog.fuzzyfind.security;

import java.util.Arrays;
import java.util.Objects;

import org.brlog.fuzzyfind.connector.ConnectorException;
import org.brlog.fuzzyfind.connector.CredentialsProvider;
import org.brlog.fuzzyfind.model.ServerProfile;

/**
 * Passwords in Eclipse secure storage under node {@code /org.brlog.fuzzyfind/<profileId>}, key {@code password}.
 * Never touches preferences, logs, exceptions or caches; when storage is unavailable it reports a user-visible message
 * and does NOT fall back to plaintext.
 */
public final class SecureStoreCredentialsProvider implements CredentialsProvider {
	public static final String NODE_ROOT = "/org.brlog.fuzzyfind"; //$NON-NLS-1$
	public static final String KEY = "password"; //$NON-NLS-1$

	private final SecretBackend backend;

	public SecureStoreCredentialsProvider(SecretBackend backend) {
		this.backend = Objects.requireNonNull(backend, "backend");
	}

	public static String nodeFor(String profileId) {
		if (profileId == null || !profileId.matches("[A-Za-z0-9][A-Za-z0-9_-]{0,63}")) { //$NON-NLS-1$
			throw new IllegalArgumentException("Illegal profile id"); //$NON-NLS-1$
		}
		return NODE_ROOT + "/" + profileId; //$NON-NLS-1$
	}

	/** Returns a fresh copy; the caller zeroes it. Null when no password is stored. */
	@Override
	public char[] getPassword(ServerProfile profile) throws ConnectorException {
		String node = nodeFor(profile.id());
		try {
			return backend.get(node, KEY);
		} catch (SecretStoreException e) {
			throw new ConnectorException(ConnectorException.ErrorKind.AUTH, e.getMessage());
		} catch (RuntimeException | LinkageError e) {
			throw new ConnectorException(ConnectorException.ErrorKind.AUTH, SecretStoreException.UNAVAILABLE);
		}
	}

	/** The given array is copied by the backend; the caller still owns (and should zero) it. */
	public void savePassword(String profileId, char[] password) throws SecretStoreException {
		Objects.requireNonNull(password, "password"); //$NON-NLS-1$
		if (password.length == 0) {
			clear(profileId);
			return;
		}
		String node = nodeFor(profileId);
		try {
			backend.put(node, KEY, Arrays.copyOf(password, password.length));
		} catch (RuntimeException | LinkageError e) {
			throw new SecretStoreException(SecretStoreException.UNAVAILABLE);
		}
	}

	/** Removes the stored password (and the node) of the profile. */
	public void clear(String profileId) throws SecretStoreException {
		String node = nodeFor(profileId);
		try {
			backend.removeNode(node);
		} catch (RuntimeException | LinkageError e) {
			throw new SecretStoreException(SecretStoreException.UNAVAILABLE);
		}
	}

	/** True if a password exists; does not decrypt it. */
	public boolean hasPassword(String profileId) throws SecretStoreException {
		String node = nodeFor(profileId);
		try {
			return backend.contains(node, KEY);
		} catch (RuntimeException | LinkageError e) {
			throw new SecretStoreException(SecretStoreException.UNAVAILABLE);
		}
	}
}
