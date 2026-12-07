package org.brlog.fuzzyfind.model;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable searchable record of one artifact (service, document type, folder, ...). Natural order is by
 * {@link ArtifactId}. Equality covers all fields.
 */
public final class ArtifactRecord implements Comparable<ArtifactRecord> {
	private final ArtifactId id;
	private final String name;
	private final String namespace;
	private final ArtifactType type;
	private final String description;
	private final String displayName;
	private final String parentFolder;
	private final Long lastModified;
	private final Map<String, String> extra;

	private ArtifactRecord(Builder b) {
		this.id = Objects.requireNonNull(b.id, "id");
		this.name = Objects.requireNonNull(b.name, "name");
		this.namespace = b.namespace == null ? "" : b.namespace;
		this.type = b.type == null ? ArtifactType.UNKNOWN : b.type;
		this.description = b.description == null ? "" : b.description;
		this.displayName = b.displayName == null || b.displayName.isEmpty() ? b.name : b.displayName;
		this.parentFolder = b.parentFolder == null ? "" : b.parentFolder;
		this.lastModified = b.lastModified;
		this.extra = Collections.unmodifiableMap(new LinkedHashMap<>(b.extra));
	}

	/** @param id required; {@link ArtifactId#qualifiedName()} is the full node name */
	public static Builder builder(ArtifactId id, String name) {
		return new Builder(id, name);
	}

	public Builder toBuilder() {
		Builder b = new Builder(id, name);
		b.namespace = namespace;
		b.type = type;
		b.description = description;
		b.displayName = displayName;
		b.parentFolder = parentFolder;
		b.lastModified = lastModified;
		b.extra.putAll(extra);
		return b;
	}

	public ArtifactId id() {
		return id;
	}

	/** Short (leaf) name, e.g. {@code myService}. */
	public String name() {
		return name;
	}

	/** Dotted namespace of the parent, e.g. {@code my.ns}; empty for top-level nodes. */
	public String namespace() {
		return namespace;
	}

	public ArtifactType type() {
		return type;
	}

	/** Never null (may be empty). */
	public String description() {
		return description;
	}

	/** Text shown in result lists; defaults to {@link #name()}. */
	public String displayName() {
		return displayName;
	}

	/** Parent folder namespace as shown in the tree; empty when top-level. */
	public String parentFolder() {
		return parentFolder;
	}

	/** Epoch millis or null when unknown. */
	public Long lastModified() {
		return lastModified;
	}

	/** Unmodifiable, insertion-ordered extra metadata (type specific; keys are connector defined). */
	public Map<String, String> extra() {
		return extra;
	}

	@Override
	public int compareTo(ArtifactRecord o) {
		return id.compareTo(o.id);
	}

	@Override
	public boolean equals(Object o) {
		if (this == o) {
			return true;
		}
		if (!(o instanceof ArtifactRecord)) {
			return false;
		}
		ArtifactRecord r = (ArtifactRecord) o;
		return id.equals(r.id) && name.equals(r.name) && namespace.equals(r.namespace) && type.equals(r.type)
				&& description.equals(r.description) && displayName.equals(r.displayName)
				&& parentFolder.equals(r.parentFolder) && Objects.equals(lastModified, r.lastModified)
				&& extra.equals(r.extra);
	}

	@Override
	public int hashCode() {
		return Objects.hash(id, name, namespace, type, description, displayName, parentFolder, lastModified, extra);
	}

	@Override
	public String toString() {
		return "ArtifactRecord[" + type + " " + id + "]";
	}

	/** Mutable builder; {@link #build()} makes the immutable copy. */
	public static final class Builder {
		private final ArtifactId id;
		private final String name;
		private String namespace;
		private ArtifactType type;
		private String description;
		private String displayName;
		private String parentFolder;
		private Long lastModified;
		private final Map<String, String> extra = new LinkedHashMap<>();

		private Builder(ArtifactId id, String name) {
			this.id = id;
			this.name = name;
		}

		public Builder namespace(String v) {
			this.namespace = v;
			return this;
		}

		public Builder type(ArtifactType v) {
			this.type = v;
			return this;
		}

		public Builder description(String v) {
			this.description = v;
			return this;
		}

		public Builder displayName(String v) {
			this.displayName = v;
			return this;
		}

		public Builder parentFolder(String v) {
			this.parentFolder = v;
			return this;
		}

		public Builder lastModified(Long v) {
			this.lastModified = v;
			return this;
		}

		public Builder extra(String key, String value) {
			this.extra.put(Objects.requireNonNull(key, "key"), value == null ? "" : value);
			return this;
		}

		public Builder extra(Map<String, String> all) {
			this.extra.clear();
			if (all != null) {
				all.forEach(this::extra);
			}
			return this;
		}

		public ArtifactRecord build() {
			return new ArtifactRecord(this);
		}
	}
}
