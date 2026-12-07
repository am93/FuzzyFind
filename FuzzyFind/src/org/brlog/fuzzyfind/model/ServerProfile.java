package org.brlog.fuzzyfind.model;

import java.util.Collection;
import java.util.Collections;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Immutable description of one Integration Server connection. It deliberately has <b>no password field</b>: secrets
 * are supplied on demand through {@link org.brlog.fuzzyfind.connector.CredentialsProvider} and kept in Eclipse secure
 * storage, never in this class, in the index or in logs.
 */
public final class ServerProfile {

	/** Transport protocol. */
	public enum Protocol {
		HTTP("http", 5555), HTTPS("https", 5543);

		private final String scheme;
		private final int defaultPort;

		Protocol(String scheme, int defaultPort) {
			this.scheme = scheme;
			this.defaultPort = defaultPort;
		}

		public String scheme() {
			return scheme;
		}

		public int defaultPort() {
			return defaultPort;
		}
	}

	public static final int DEFAULT_CONNECT_TIMEOUT_MILLIS = 10_000;
	public static final int DEFAULT_READ_TIMEOUT_MILLIS = 60_000;

	private final String id;
	private final String name;
	private final Protocol protocol;
	private final String host;
	private final int port;
	private final String username;
	private final int connectTimeoutMillis;
	private final int readTimeoutMillis;
	private final Set<String> excludedPackages;

	private ServerProfile(Builder b) {
		this.id = b.id == null || b.id.isBlank() ? UUID.randomUUID().toString() : b.id;
		this.name = nonNull(b.name, "name");
		this.protocol = Objects.requireNonNull(b.protocol, "protocol");
		this.host = nonNull(b.host, "host");
		this.port = b.port > 0 ? b.port : b.protocol.defaultPort();
		if (this.port > 65535) {
			throw new IllegalArgumentException("port out of range: " + b.port);
		}
		this.username = b.username == null ? "" : b.username;
		this.connectTimeoutMillis = positive(b.connectTimeoutMillis, "connectTimeoutMillis");
		this.readTimeoutMillis = positive(b.readTimeoutMillis, "readTimeoutMillis");
		this.excludedPackages = Collections.unmodifiableSet(new TreeSet<>(b.excludedPackages));
	}

	private static String nonNull(String s, String what) {
		if (s == null || s.isBlank()) {
			throw new IllegalArgumentException(what + " must not be blank");
		}
		return s.trim();
	}

	private static int positive(int v, String what) {
		if (v <= 0) {
			throw new IllegalArgumentException(what + " must be > 0");
		}
		return v;
	}

	public static Builder builder() {
		return new Builder();
	}

	/** Builder pre-filled with this profile's values (use to create a modified copy). */
	public Builder toBuilder() {
		Builder b = new Builder();
		b.id = id;
		b.name = name;
		b.protocol = protocol;
		b.host = host;
		b.port = port;
		b.username = username;
		b.connectTimeoutMillis = connectTimeoutMillis;
		b.readTimeoutMillis = readTimeoutMillis;
		b.excludedPackages.addAll(excludedPackages);
		return b;
	}

	/** Stable UUID string; also the key of the per-profile index directory. */
	public String id() {
		return id;
	}

	public String name() {
		return name;
	}

	public Protocol protocol() {
		return protocol;
	}

	public String host() {
		return host;
	}

	public int port() {
		return port;
	}

	/** User name, possibly empty. The matching password is NOT part of the profile. */
	public String username() {
		return username;
	}

	public int connectTimeoutMillis() {
		return connectTimeoutMillis;
	}

	public int readTimeoutMillis() {
		return readTimeoutMillis;
	}

	/** Names of packages that must not be scanned (unmodifiable, sorted). */
	public Set<String> excludedPackages() {
		return excludedPackages;
	}

	/** {@code scheme://host:port}, without credentials. */
	public String baseUrl() {
		return protocol.scheme() + "://" + host + ":" + port;
	}

	@Override
	public boolean equals(Object o) {
		if (this == o) {
			return true;
		}
		if (!(o instanceof ServerProfile)) {
			return false;
		}
		ServerProfile p = (ServerProfile) o;
		return port == p.port && connectTimeoutMillis == p.connectTimeoutMillis
				&& readTimeoutMillis == p.readTimeoutMillis && id.equals(p.id) && name.equals(p.name)
				&& protocol == p.protocol && host.equals(p.host) && username.equals(p.username)
				&& excludedPackages.equals(p.excludedPackages);
	}

	@Override
	public int hashCode() {
		return Objects.hash(id, name, protocol, host, port, username, connectTimeoutMillis, readTimeoutMillis,
				excludedPackages);
	}

	@Override
	public String toString() {
		return "ServerProfile[" + name + " " + baseUrl() + " user=" + username + " id=" + id + "]";
	}

	/** Mutable builder; {@link #build()} validates. */
	public static final class Builder {
		private String id;
		private String name;
		private Protocol protocol = Protocol.HTTP;
		private String host;
		private int port;
		private String username;
		private int connectTimeoutMillis = DEFAULT_CONNECT_TIMEOUT_MILLIS;
		private int readTimeoutMillis = DEFAULT_READ_TIMEOUT_MILLIS;
		private final Set<String> excludedPackages = new TreeSet<>();

		private Builder() {
		}

		/** Optional; a random UUID is generated when absent. */
		public Builder id(String v) {
			this.id = v;
			return this;
		}

		public Builder name(String v) {
			this.name = v;
			return this;
		}

		public Builder protocol(Protocol v) {
			this.protocol = v;
			return this;
		}

		public Builder host(String v) {
			this.host = v;
			return this;
		}

		/** 0 or less means the protocol's default port. */
		public Builder port(int v) {
			this.port = v;
			return this;
		}

		public Builder username(String v) {
			this.username = v;
			return this;
		}

		public Builder connectTimeoutMillis(int v) {
			this.connectTimeoutMillis = v;
			return this;
		}

		public Builder readTimeoutMillis(int v) {
			this.readTimeoutMillis = v;
			return this;
		}

		public Builder excludedPackages(Collection<String> v) {
			this.excludedPackages.clear();
			if (v != null) {
				this.excludedPackages.addAll(v);
			}
			return this;
		}

		public ServerProfile build() {
			return new ServerProfile(this);
		}
	}
}
