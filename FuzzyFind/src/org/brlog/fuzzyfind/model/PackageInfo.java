package org.brlog.fuzzyfind.model;

import java.util.Objects;

/** Immutable description of an Integration Server package as reported by the server. */
public final class PackageInfo {
	private final String name;
	private final String description;
	private final boolean enabled;
	private final String version;
	private final Long lastModified;

	/**
	 * @param name         package name (required)
	 * @param description  may be null (stored as empty)
	 * @param enabled      whether the package is enabled on the server
	 * @param version      package version or null if unknown
	 * @param lastModified epoch millis or null if unknown
	 */
	public PackageInfo(String name, String description, boolean enabled, String version, Long lastModified) {
		if (name == null || name.isBlank()) {
			throw new IllegalArgumentException("package name must not be blank");
		}
		this.name = name;
		this.description = description == null ? "" : description;
		this.enabled = enabled;
		this.version = version;
		this.lastModified = lastModified;
	}

	public String name() {
		return name;
	}

	public String description() {
		return description;
	}

	public boolean enabled() {
		return enabled;
	}

	/** Package version, or null if the server did not report one. */
	public String version() {
		return version;
	}

	/** Epoch millis, or null if unknown. */
	public Long lastModified() {
		return lastModified;
	}

	@Override
	public boolean equals(Object o) {
		if (this == o) {
			return true;
		}
		if (!(o instanceof PackageInfo)) {
			return false;
		}
		PackageInfo p = (PackageInfo) o;
		return enabled == p.enabled && name.equals(p.name) && description.equals(p.description)
				&& Objects.equals(version, p.version) && Objects.equals(lastModified, p.lastModified);
	}

	@Override
	public int hashCode() {
		return Objects.hash(name, description, enabled, version, lastModified);
	}

	@Override
	public String toString() {
		return "PackageInfo[" + name + (enabled ? "" : ", disabled") + "]";
	}
}
