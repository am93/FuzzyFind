package org.brlog.fuzzyfind.tests.prefs;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.brlog.fuzzyfind.model.ServerProfile;
import org.brlog.fuzzyfind.prefs.ProfileCodec;
import org.junit.jupiter.api.Test;

class ProfileCodecTest {
	private static ServerProfile profile(String id, String host) {
		return ServerProfile.builder().id(id).name("n-" + id).host(host).protocol(ServerProfile.Protocol.HTTPS).port(5543)
				.username("u").build();
	}

	@Test
	void profilesWithInvalidHostsAreSkippedAndCounted() {
		String doc = ProfileCodec.encode(List.of(profile("a", "good.example.com"), profile("b", "evil.example.com:80"),
				profile("c", "x%40y"), profile("d", "[::1]")), null);
		ProfileCodec.Decoded d = ProfileCodec.decode(doc);
		assertEquals(List.of("a", "d"), d.profiles.stream().map(ServerProfile::id).toList());
		assertEquals(2, d.skipped);
	}

	@Test
	void damagedEntriesAreCountedAsSkippedToo() {
		String doc = "version=1\ncount=2\np0.id=a\np0.name=n\np0.protocol=NOPE\np0.host=h\n"
				+ "p1.id=b\np1.name=n\np1.protocol=HTTPS\np1.host=h.example.com\np1.port=70000\n";
		ProfileCodec.Decoded d = ProfileCodec.decode(doc);
		assertEquals(0, d.profiles.size());
		assertEquals(2, d.skipped);
	}
}
