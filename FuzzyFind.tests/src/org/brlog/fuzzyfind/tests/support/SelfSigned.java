package org.brlog.fuzzyfind.tests.support;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

/** Generates a throw-away self-signed certificate with the JDK's keytool (test only). */
public final class SelfSigned {
	public final SSLContext serverContext;
	/** Client context that trusts exactly this certificate; ONLY used as a positive control in tests. */
	public final SSLContext trustingClientContext;

	private SelfSigned(SSLContext server, SSLContext client) {
		this.serverContext = server;
		this.trustingClientContext = client;
	}

	/** @return null if keytool is not available in this JVM's installation */
	public static SelfSigned create() throws Exception {
		Path keytool = Path.of(System.getProperty("java.home"), "bin", "keytool");
		if (!Files.isExecutable(keytool)) {
			return null;
		}
		Path dir = Files.createTempDirectory("ff-tls");
		Path ks = dir.resolve("ks.p12");
		Process p = new ProcessBuilder(keytool.toString(), "-genkeypair", "-alias", "t", "-keyalg", "RSA", "-keysize",
				"2048", "-validity", "2", "-dname", "CN=localhost", "-ext", "SAN=dns:localhost,ip:127.0.0.1",
				"-keystore", ks.toString(), "-storetype", "PKCS12", "-storepass", "changeit", "-keypass", "changeit")
						.redirectErrorStream(true).start();
		try (InputStream in = p.getInputStream()) {
			in.transferTo(java.io.OutputStream.nullOutputStream());
		}
		if (!p.waitFor(60, TimeUnit.SECONDS) || p.exitValue() != 0) {
			throw new IOException("keytool failed");
		}
		KeyStore store = KeyStore.getInstance("PKCS12");
		try (InputStream in = Files.newInputStream(ks)) {
			store.load(in, "changeit".toCharArray());
		}
		KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
		kmf.init(store, "changeit".toCharArray());
		SSLContext server = SSLContext.getInstance("TLS");
		server.init(kmf.getKeyManagers(), null, null);
		TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
		tmf.init(store);
		SSLContext client = SSLContext.getInstance("TLS");
		client.init(null, tmf.getTrustManagers(), null);
		Files.deleteIfExists(ks);
		Files.deleteIfExists(dir);
		return new SelfSigned(server, client);
	}
}
