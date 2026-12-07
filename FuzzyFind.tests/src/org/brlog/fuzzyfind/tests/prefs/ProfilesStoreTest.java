package org.brlog.fuzzyfind.tests.prefs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.brlog.fuzzyfind.model.ServerProfile;
import org.brlog.fuzzyfind.prefs.InMemoryProfileStorage;
import org.brlog.fuzzyfind.prefs.ProfileCodec;
import org.brlog.fuzzyfind.prefs.ProfilesStore;
import org.junit.jupiter.api.Test;

class ProfilesStoreTest {

	private static ServerProfile profile(String name, String host) {
		return ServerProfile.builder().name(name).host(host).protocol(ServerProfile.Protocol.HTTPS).port(5543)
				.username("admin").connectTimeoutMillis(3000).readTimeoutMillis(9000)
				.excludedPackages(List.of("WmRoot", "Default")).build();
	}

	@Test
	void roundTripKeepsAllNonSecretFields() {
		InMemoryProfileStorage storage = new InMemoryProfileStorage();
		ProfilesStore a = new ProfilesStore(storage);
		ServerProfile p = profile("Dev", "dev.example.com");
		a.save(p);
		a.setLastSelectedId(p.id());

		ProfilesStore b = new ProfilesStore(storage); // fresh instance reads the persisted document
		assertEquals(1, b.list().size());
		assertEquals(p, b.find(p.id()).orElseThrow());
		assertEquals(p.id(), b.lastSelectedId().orElseThrow());
	}

	@Test
	void multipleProfilesSortedByNameAndReplaceById() {
		ProfilesStore s = new ProfilesStore(new InMemoryProfileStorage());
		ServerProfile z = profile("zeta", "z");
		ServerProfile a = profile("Alpha", "a");
		s.save(z);
		s.save(a);
		assertEquals(List.of("Alpha", "zeta"), s.list().stream().map(ServerProfile::name).toList());
		s.save(a.toBuilder().host("a2").build());
		assertEquals(2, s.list().size());
		assertEquals("a2", s.find(a.id()).orElseThrow().host());
	}

	@Test
	void deleteRemovesAndClearsLastSelected() {
		InMemoryProfileStorage st = new InMemoryProfileStorage();
		ProfilesStore s = new ProfilesStore(st);
		ServerProfile p = profile("one", "h");
		s.save(p);
		s.setLastSelectedId(p.id());
		s.delete(p.id());
		assertTrue(s.list().isEmpty());
		assertFalse(s.lastSelectedId().isPresent());
		assertTrue(new ProfilesStore(st).list().isEmpty());
	}

	@Test
	void listenersAreNotifiedOnSaveAndDelete() {
		ProfilesStore s = new ProfilesStore(new InMemoryProfileStorage());
		AtomicInteger n = new AtomicInteger();
		s.addChangeListener(n::incrementAndGet);
		ServerProfile p = profile("x", "h");
		s.save(p);
		s.delete(p.id());
		s.delete(p.id()); // no-op, no notification
		assertEquals(2, n.get());
	}

	@Test
	void documentNeverContainsPasswordLikeKeys() {
		String doc = ProfileCodec.encode(List.of(profile("n", "h")), null);
		assertFalse(doc.toLowerCase().contains("password"));
		assertTrue(doc.contains("version=1"));
	}

	@Test
	void garbageAndFutureVersionsDecodeToEmpty() {
		assertTrue(ProfileCodec.decode(null).profiles.isEmpty());
		assertTrue(ProfileCodec.decode("\u0000not a doc").profiles.isEmpty());
		assertTrue(ProfileCodec.decode("version=99\ncount=1\np0.id=a\np0.name=n\np0.host=h").profiles.isEmpty());
	}

	@Test
	void damagedEntryIsSkippedOthersKept() {
		String doc = "version=1\ncount=2\np0.id=a\np0.name=ok\np0.host=h\np0.protocol=HTTP\np0.port=80\n"
				+ "p1.id=b\np1.name=\np1.host=h\n";
		List<ServerProfile> l = ProfileCodec.decode(doc).profiles;
		assertEquals(1, l.size());
		assertEquals("ok", l.get(0).name());
	}

	@Test
	void specialCharactersSurviveRoundTrip() {
		ServerProfile p = ServerProfile.builder().name("Prod = \"x\"\nline2 ä").host("h").build();
		ProfileCodec.Decoded d = ProfileCodec.decode(ProfileCodec.encode(List.of(p), null));
		assertEquals(p, d.profiles.get(0));
	}

	@Test
	void packageListParsing() {
		assertEquals(List.of("A", "B", "C"), ProfileCodec.parsePackageList("A, B;\nC,,"));
		assertEquals("A, B", ProfileCodec.formatPackageList(new java.util.TreeSet<>(List.of("B", "A"))));
	}

	/** Storage whose writes can be switched to fail. */
	private static final class FlakyStorage implements org.brlog.fuzzyfind.prefs.ProfileStorage {
		private String doc;
		boolean failWrites;

		@Override
		public synchronized String read() {
			return doc;
		}

		@Override
		public synchronized void write(String document) throws java.io.IOException {
			if (failWrites) {
				throw new java.io.IOException("disk full");
			}
			doc = document;
		}
	}

	@Test
	void failedSaveLeavesMemoryAndStorageUnchangedAndDoesNotNotify() {
		FlakyStorage st = new FlakyStorage();
		ProfilesStore s = new ProfilesStore(st);
		ServerProfile a = profile("a", "h");
		s.save(a);
		AtomicInteger n = new AtomicInteger();
		s.addChangeListener(n::incrementAndGet);
		st.failWrites = true;
		assertThrows(IllegalStateException.class, () -> s.save(profile("b", "h2")));
		assertThrows(IllegalStateException.class, () -> s.save(a.toBuilder().host("changed").build()));
		assertEquals(List.of(a), s.list());
		assertEquals(0, n.get());
		st.failWrites = false;
		assertEquals(List.of(a), new ProfilesStore(st).list());
	}

	@Test
	void failedDeleteKeepsTheProfileAndTheSelection() {
		FlakyStorage st = new FlakyStorage();
		ProfilesStore s = new ProfilesStore(st);
		ServerProfile a = profile("a", "h");
		s.save(a);
		s.setLastSelectedId(a.id());
		st.failWrites = true;
		assertThrows(IllegalStateException.class, () -> s.delete(a.id()));
		assertEquals(1, s.list().size());
		assertEquals(a.id(), s.lastSelectedId().orElseThrow());
		st.failWrites = false;
		s.delete(a.id());
		assertTrue(s.list().isEmpty());
	}

	@Test
	void failedSetLastSelectedIdKeepsThePreviousValue() {
		FlakyStorage st = new FlakyStorage();
		ProfilesStore s = new ProfilesStore(st);
		ServerProfile a = profile("a", "h");
		ServerProfile b = profile("b", "h");
		s.save(a);
		s.save(b);
		s.setLastSelectedId(a.id());
		st.failWrites = true;
		assertThrows(IllegalStateException.class, () -> s.setLastSelectedId(b.id()));
		assertEquals(a.id(), s.lastSelectedId().orElseThrow());
	}
}
