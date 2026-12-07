package org.brlog.fuzzyfind.tests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import org.brlog.fuzzyfind.connector.ConnectorException;
import org.brlog.fuzzyfind.connector.CredentialScrubber;
import org.brlog.fuzzyfind.connector.ReadOnlyServiceAllowlist;
import org.brlog.fuzzyfind.index.CacheLocator;
import org.brlog.fuzzyfind.model.ArtifactId;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.ArtifactType;
import org.brlog.fuzzyfind.model.ServerProfile;
import org.brlog.fuzzyfind.search.SearchQuery;
import org.junit.jupiter.api.Test;

class ModelSmokeTest {

	private static ArtifactRecord rec(String pkg, String qn, ArtifactType type) {
		return ArtifactRecord.builder(new ArtifactId("p1", pkg, qn), qn.substring(qn.indexOf(':') + 1))
				.namespace(qn.substring(0, qn.indexOf(':'))).type(type).build();
	}

	@Test
	void artifactIdEqualityAndOrdering() {
		ArtifactId a = new ArtifactId("p1", "PkgA", "ns:a");
		ArtifactId a2 = new ArtifactId("p1", "PkgA", "ns:a");
		ArtifactId b = new ArtifactId("p1", "PkgA", "ns:b");
		ArtifactId c = new ArtifactId("p1", "PkgB", "ns:a");
		assertEquals(a, a2);
		assertEquals(a.hashCode(), a2.hashCode());
		assertNotEquals(a, b);
		List<ArtifactId> l = new ArrayList<>(List.of(c, b, a));
		Collections.sort(l);
		assertEquals(List.of(a, b, c), l);
	}

	@Test
	void artifactTypeLookupPreservesUnknownIds() {
		assertSame(ArtifactType.SERVICE_FLOW, ArtifactType.of("service.flow"));
		assertSame(ArtifactType.UNKNOWN, ArtifactType.of(null));
		ArtifactType future = ArtifactType.of("something.new");
		assertEquals("something.new", future.id());
		assertFalse(future.isRegistered());
		assertEquals(ArtifactType.of("something.new"), future);
		assertTrue(ArtifactType.values().contains(ArtifactType.TRIGGER));
	}

	@Test
	void recordIsImmutableAndOrdered() {
		ArtifactRecord r1 = ArtifactRecord.builder(new ArtifactId("p1", "A", "ns:x"), "x").extra("k", "v").build();
		assertThrows(UnsupportedOperationException.class, () -> r1.extra().put("a", "b"));
		assertEquals("x", r1.displayName());
		assertTrue(rec("A", "ns:a", ArtifactType.FOLDER).compareTo(rec("A", "ns:b", ArtifactType.FOLDER)) < 0);
		assertEquals(r1, r1.toBuilder().build());
	}

	@Test
	void profileHasNoSecretsAndDefaults() {
		ServerProfile p = ServerProfile.builder().name("dev").protocol(ServerProfile.Protocol.HTTPS).host("is.example")
				.username("u").excludedPackages(Set.of("WmRoot", "Default")).build();
		assertEquals(5543, p.port());
		assertEquals("https://is.example:5543", p.baseUrl());
		assertEquals(p, p.toBuilder().build());
		assertThrows(UnsupportedOperationException.class, () -> p.excludedPackages().add("x"));
		assertEquals(36, p.id().length());
	}

	@Test
	void scrubberAndAllowlistAreSafeByDefault() {
		assertFalse(CredentialScrubber.scrub("GET https://u:secret@host/x password=abc Authorization: Basic Zm9vOmJhcg==")
				.contains("secret"));
		ConnectorException e = new ConnectorException(ConnectorException.ErrorKind.AUTH, "bad password=hunter2");
		assertFalse(e.getMessage().contains("hunter2"));
		assertThrows(ConnectorException.class, () -> ReadOnlyServiceAllowlist.requireAllowed("any:service"));
	}

	@Test
	void queryAndCacheLocatorGuards() {
		SearchQuery q = SearchQuery.builder().text("  foo ").namespacePrefix("ns").profileId("p1").build();
		assertEquals("foo", q.text());
		assertTrue(q.acceptsProfile("p1"));
		assertFalse(q.acceptsProfile("p2"));
		assertTrue(q.acceptsRecord(rec("A", "ns.sub:foo", ArtifactType.SERVICE_FLOW)));
		assertFalse(q.acceptsRecord(rec("A", "other:foo", ArtifactType.SERVICE_FLOW)));
		CacheLocator loc = new CacheLocator(java.nio.file.Path.of("target", "cache-test"));
		assertThrows(IllegalArgumentException.class, () -> loc.profileDir("../evil"));
		assertTrue(loc.generationDir("p1", 3).endsWith(java.nio.file.Path.of("p1", "gen-3")));
	}
}
