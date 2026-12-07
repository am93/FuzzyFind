package org.brlog.fuzzyfind.security;

/** Narrow abstraction over Eclipse secure storage so the provider can be tested with a fake. */
public interface SecretBackend {
	/** @return the secret or null if absent */
	char[] get(String node, String key) throws SecretStoreException;

	/** Stores the secret encrypted. */
	void put(String node, String key, char[] value) throws SecretStoreException;

	boolean contains(String node, String key) throws SecretStoreException;

	/** Removes the whole node (all keys), no error if absent. */
	void removeNode(String node) throws SecretStoreException;
}
