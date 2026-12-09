package org.brlog.fuzzyfind.tests.connector;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.brlog.fuzzyfind.connector.CredentialScrubber;
import org.junit.jupiter.api.Test;

class CredentialScrubberTest {
	private static void masked(String in, String secret) {
		String out = CredentialScrubber.scrub(in);
		assertFalse(out.contains(secret), in + " -> " + out);
	}

	@Test
	void masksSecretLikeKeysInEveryNotation() {
		masked("password=s3cr3t", "s3cr3t");
		masked("passwd: s3cr3t", "s3cr3t");
		masked("pwd=s3cr3t", "s3cr3t");
		masked("{\"password\":\"s3cr3t\"}", "s3cr3t");
		masked("{\"dbPass\": \"s3cr3t\"}", "s3cr3t");
		masked("{\"passphrase\":\"s3cr3t\"}", "s3cr3t");
		masked("client_secret=s3cr3t&x=1", "s3cr3t");
		masked("{\"accessToken\":\"s3cr3t\"}", "s3cr3t");
		masked("apikey=s3cr3t", "s3cr3t");
		masked("x-api-key: s3cr3t", "s3cr3t");
		masked("{\"password\":\"two words\"}", "words");
		masked("Authorization: Basic Zm9vOmJhcg==", "Zm9vOmJhcg");
	}

	@Test
	void masksUserAndConnectionAttributes() {
		masked("{\"dbUser\":\"scott\"}", "scott");
		masked("{\"userName\":\"scott\"}", "scott");
		masked("connection.user=scott", "scott");
		masked("{\"user\":\"scott\"}", "scott");
		masked("jdbc:oracle:thin:@db1.internal:1521/ORCL", "db1.internal");
		masked("url jdbc:postgresql://db1.internal/x?user=a&password=b", "db1.internal");
		masked("https://scott:tiger@host/x", "tiger");
		masked("https://scott@host/x", "scott");
	}

	@Test
	void doesNotDamageHarmlessText() {
		String t = "wm.server.ns:getNodeList package=PkgA bypass passed guid=1 -> HTTP 200, type=service";
		assertEquals(t, CredentialScrubber.scrub(t));
	}

	@Test
	void sensitiveKeyDetection() {
		for (String k : new String[] { "password", "dbPassword", "dbPass", "db_pass", "connection.user", "userName",
				"jdbcUrl", "connectionURL", "serverName", "secretKey", "apiKey", "authToken", "host", "pwd" }) {
			assertTrue(CredentialScrubber.isSensitiveKey(k), k);
		}
		for (String k : new String[] { "type", "description", "packageName", "enabled", "state", "keyboard", "version",
				"bypass", "guid" }) {
			assertFalse(CredentialScrubber.isSensitiveKey(k), k);
		}
	}

	@Test
	void sampleScrubbingAlsoRemovesAddressesAndEmails() {
		String out = CredentialScrubber.scrubSample("10.1.2.3 and bob@corp.example");
		assertEquals("<ip> and <email>", out);
	}
}
