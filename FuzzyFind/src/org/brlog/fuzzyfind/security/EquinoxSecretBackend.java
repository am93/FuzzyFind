package org.brlog.fuzzyfind.security;

import org.eclipse.equinox.security.storage.ISecurePreferences;
import org.eclipse.equinox.security.storage.SecurePreferencesFactory;
import org.eclipse.equinox.security.storage.StorageException;

/**
 * {@link SecretBackend} on {@code org.eclipse.equinox.security} secure storage (values are stored encrypted). Note: the
 * Equinox API works with {@link String}, so the password exists briefly as a String inside this class; it is never
 * logged or kept.
 */
public final class EquinoxSecretBackend implements SecretBackend {

	private static final String MESSAGE = "Secure storage is not available (locked, access denied or the master password" //$NON-NLS-1$
			+ " prompt was cancelled). The password was not read or saved."; //$NON-NLS-1$

	private interface Action<T> {
		T run() throws StorageException, java.io.IOException, SecretStoreException;
	}

	/**
	 * Runs a secure-storage action and turns every failure into a {@link SecretStoreException} with a user-readable
	 * message (never the cause: it could carry secrets). A missing/broken security provider fragment shows up as a
	 * {@link LinkageError}; this may also be reached from a background job, in which case an unanswered master password
	 * prompt ends up as a StorageException and is reported the same way. There is no plaintext fallback.
	 */
	private static <T> T guarded(Action<T> a) throws SecretStoreException {
		try {
			return a.run();
		} catch (SecretStoreException e) {
			throw e;
		} catch (StorageException | java.io.IOException e) {
			throw new SecretStoreException(MESSAGE); // cause omitted on purpose
		} catch (RuntimeException | LinkageError e) {
			throw new SecretStoreException(SecretStoreException.UNAVAILABLE);
		}
	}

	private ISecurePreferences root() throws SecretStoreException {
		ISecurePreferences r = SecurePreferencesFactory.getDefault();
		if (r == null) {
			throw new SecretStoreException(SecretStoreException.UNAVAILABLE);
		}
		return r;
	}

	@Override
	public char[] get(String node, String key) throws SecretStoreException {
		return guarded(() -> {
			ISecurePreferences root = root();
			if (!root.nodeExists(node)) {
				return null;
			}
			String v = root.node(node).get(key, null);
			return v == null ? null : v.toCharArray();
		});
	}

	@Override
	public void put(String node, String key, char[] value) throws SecretStoreException {
		guarded(() -> {
			ISecurePreferences n = root().node(node);
			n.put(key, new String(value), true);
			n.flush();
			return null;
		});
	}

	@Override
	public boolean contains(String node, String key) throws SecretStoreException {
		return guarded(() -> {
			ISecurePreferences root = root();
			if (!root.nodeExists(node)) {
				return Boolean.FALSE;
			}
			// Listing keys does not decrypt values and does not prompt for the master password.
			for (String k : root.node(node).keys()) {
				if (k.equals(key)) {
					return Boolean.TRUE;
				}
			}
			return Boolean.FALSE;
		});
	}

	@Override
	public void removeNode(String node) throws SecretStoreException {
		guarded(() -> {
			ISecurePreferences root = root();
			if (root.nodeExists(node)) {
				root.node(node).removeNode();
				root.flush();
			}
			return null;
		});
	}
}
