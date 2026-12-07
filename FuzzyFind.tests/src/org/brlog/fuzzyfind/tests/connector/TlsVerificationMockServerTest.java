package org.brlog.fuzzyfind.tests.connector;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Base64;

import org.brlog.fuzzyfind.connector.CancellationToken;
import org.brlog.fuzzyfind.connector.ConnectionStatus;
import org.brlog.fuzzyfind.connector.ConnectorException;
import org.brlog.fuzzyfind.connector.ConnectorException.ErrorKind;
import org.brlog.fuzzyfind.connector.HttpInvokeConnectorFactory;
import org.brlog.fuzzyfind.connector.IsConnector;
import org.brlog.fuzzyfind.tests.support.MockIsServer;
import org.brlog.fuzzyfind.tests.support.SelfSigned;
import org.junit.jupiter.api.Test;

/**
 * Proves that certificate verification is ON: an HTTPS server with an untrusted self-signed certificate must be
 * rejected with {@link ErrorKind#TLS} and must never see a request.
 */
class TlsVerificationMockServerTest {
	@Test
	void selfSignedCertificateIsRejectedAsTls() throws Exception {
		SelfSigned cert = SelfSigned.create();
		assertNotNull(cert, "keytool not found in java.home; cannot generate the test certificate");
		try (MockIsServer server = MockIsServer.https(cert.serverContext)) {
			// Positive control: the same server answers a client that explicitly trusts its certificate.
			HttpClient trusting = HttpClient.newBuilder().sslContext(cert.trustingClientContext).build();
			String auth = "Basic " + Base64.getEncoder()
					.encodeToString((MockIsServer.USER + ":" + MockIsServer.PASSWORD).getBytes());
			HttpResponse<String> ok = trusting.send(
					HttpRequest.newBuilder(URI.create("https://localhost:" + server.port()
							+ "/invoke/wm.server.packages/packageList")).header("Authorization", auth).build(),
					HttpResponse.BodyHandlers.ofString());
			assertEquals(200, ok.statusCode());
			server.clearLog();

			try (IsConnector c = new HttpInvokeConnectorFactory().create(server.profile("tls"),
					p -> MockIsServer.PASSWORD.toCharArray())) {
				ConnectorException e = assertThrows(ConnectorException.class,
						() -> c.listPackages(CancellationToken.NONE));
				assertEquals(ErrorKind.TLS, e.kind());
				ConnectionStatus st = c.testConnection();
				assertFalse(st.isOk());
				assertEquals(ErrorKind.TLS, st.errorKind());
				assertFalse(st.message().contains(MockIsServer.PASSWORD));
			}
			assertTrue(server.requestLog().isEmpty(), "no HTTP request may reach the server after a failed handshake");
		}
	}
}
