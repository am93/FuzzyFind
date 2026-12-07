package org.brlog.fuzzyfind.tests.security;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import org.brlog.fuzzyfind.connector.ConnectorException;
import org.brlog.fuzzyfind.model.ServerProfile;
import org.brlog.fuzzyfind.security.SecretBackend;
import org.brlog.fuzzyfind.security.SecretStoreException;
import org.brlog.fuzzyfind.security.SecureStoreCredentialsProvider;
import org.junit.jupiter.api.Test;

class SecureStoreCredentialsProviderTest {

	private static final class FakeBackend implements SecretBackend {
		final Map<String, char[]> data = new HashMap<>();
		boolean locked;

		private void check() throws SecretStoreException {
			if (locked) {
				throw new SecretStoreException("Secure storage is not available (locked).");
			}
		}

		@Override
		public char[] get(String node, String key) throws SecretStoreException {
			check();
			char[] v = data.get(node + "#" + key);
			return v == null ? null : v.clone();
		}

		@Override
		public void put(String node, String key, char[] value) throws SecretStoreException {
			check();
			data.put(node + "#" + key, value.clone());
		}

		@Override
		public boolean contains(String node, String key) throws SecretStoreException {
			check();
			return data.containsKey(node + "#" + key);
		}

		@Override
		public void removeNode(String node) throws SecretStoreException {
			check();
			data.keySet().removeIf(k -> k.startsWith(node + "#"));
		}
	}

	private static ServerProfile profile() {
		return ServerProfile.builder().name("n").host("h").build();
	}

	@Test
	void saveReadClearHas() throws Exception {
		FakeBackend b = new FakeBackend();
		SecureStoreCredentialsProvider p = new SecureStoreCredentialsProvider(b);
		ServerProfile sp = profile();
		assertFalse(p.hasPassword(sp.id()));
		assertNull(p.getPassword(sp));
		p.savePassword(sp.id(), "s3cret".toCharArray());
		assertTrue(p.hasPassword(sp.id()));
		assertArrayEquals("s3cret".toCharArray(), p.getPassword(sp));
		assertTrue(b.data.containsKey("/org.brlog.fuzzyfind/" + sp.id() + "#password"));
		p.clear(sp.id());
		assertFalse(p.hasPassword(sp.id()));
	}

	@Test
	void eachCallReturnsAFreshCopyTheCallerMayZero() throws Exception {
		SecureStoreCredentialsProvider p = new SecureStoreCredentialsProvider(new FakeBackend());
		ServerProfile sp = profile();
		p.savePassword(sp.id(), "abc".toCharArray());
		char[] one = p.getPassword(sp);
		Arrays.fill(one, '\0');
		char[] two = p.getPassword(sp);
		assertNotSame(one, two);
		assertArrayEquals("abc".toCharArray(), two);
	}

	@Test
	void savingCallersArrayIsNotRetained() throws Exception {
		FakeBackend b = new FakeBackend();
		SecureStoreCredentialsProvider p = new SecureStoreCredentialsProvider(b);
		ServerProfile sp = profile();
		char[] pw = "abc".toCharArray();
		p.savePassword(sp.id(), pw);
		Arrays.fill(pw, '\0');
		assertArrayEquals("abc".toCharArray(), p.getPassword(sp));
	}

	@Test
	void emptyPasswordClears() throws Exception {
		SecureStoreCredentialsProvider p = new SecureStoreCredentialsProvider(new FakeBackend());
		ServerProfile sp = profile();
		p.savePassword(sp.id(), "x".toCharArray());
		p.savePassword(sp.id(), new char[0]);
		assertFalse(p.hasPassword(sp.id()));
	}

	@Test
	void lockedStorageIsAnAuthErrorWithoutPlaintextFallback() throws Exception {
		FakeBackend b = new FakeBackend();
		SecureStoreCredentialsProvider p = new SecureStoreCredentialsProvider(b);
		ServerProfile sp = profile();
		p.savePassword(sp.id(), "pw-value".toCharArray());
		b.locked = true;
		ConnectorException e = assertThrows(ConnectorException.class, () -> p.getPassword(sp));
		assertEquals(ConnectorException.ErrorKind.AUTH, e.kind());
		assertFalse(e.getMessage().contains("pw-value"));
		assertThrows(SecretStoreException.class, () -> p.savePassword(sp.id(), "new".toCharArray()));
		assertThrows(SecretStoreException.class, () -> p.hasPassword(sp.id()));
	}

	@Test
	void unsafeProfileIdsAreRejected() {
		assertThrows(IllegalArgumentException.class, () -> SecureStoreCredentialsProvider.nodeFor("../x"));
		assertThrows(IllegalArgumentException.class, () -> SecureStoreCredentialsProvider.nodeFor(null));
		assertEquals("/org.brlog.fuzzyfind/abc-1", SecureStoreCredentialsProvider.nodeFor("abc-1"));
	}

	/** Simulates absent security provider fragments / a broken storage implementation. */
	private static final class BrokenBackend implements SecretBackend {
		private final Throwable failure;

		BrokenBackend(Throwable failure) {
			this.failure = failure;
		}

		private <T> T fail() {
			if (failure instanceof Error) {
				throw (Error) failure;
			}
			throw (RuntimeException) failure;
		}

		@Override
		public char[] get(String node, String key) {
			return fail();
		}

		@Override
		public void put(String node, String key, char[] value) {
			fail();
		}

		@Override
		public boolean contains(String node, String key) {
			return fail();
		}

		@Override
		public void removeNode(String node) {
			fail();
		}
	}

	@Test
	void linkageErrorAndRuntimeFailuresBecomeUserReadableErrorsWithoutFallback() throws Exception {
		for (Throwable t : new Throwable[] { new NoClassDefFoundError("org/eclipse/equinox/internal/security/x"),
				new LinkageError("boom"), new IllegalStateException("provider missing") }) {
			SecureStoreCredentialsProvider p = new SecureStoreCredentialsProvider(new BrokenBackend(t));
			ServerProfile sp = profile();
			SecretStoreException e = assertThrows(SecretStoreException.class,
					() -> p.savePassword(sp.id(), "pw-value".toCharArray()));
			assertEquals(SecretStoreException.UNAVAILABLE, e.getMessage());
			assertTrue(e.getMessage().contains("Secure storage is unavailable in this installation"));
			assertThrows(SecretStoreException.class, () -> p.hasPassword(sp.id()));
			assertThrows(SecretStoreException.class, () -> p.clear(sp.id()));
			ConnectorException ce = assertThrows(ConnectorException.class, () -> p.getPassword(sp));
			assertEquals(ConnectorException.ErrorKind.AUTH, ce.kind());
			assertEquals(SecretStoreException.UNAVAILABLE, ce.getMessage());
		}
	}
}
