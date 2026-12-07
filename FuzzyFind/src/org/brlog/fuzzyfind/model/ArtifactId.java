package org.brlog.fuzzyfind.model;

import java.util.Comparator;
import java.util.Objects;

/**
 * Identity of an artifact: server profile + package + Integration Server qualified name
 * ({@code ns.sub:name}; folders use the dotted namespace only, e.g. {@code ns.sub}). Natural order: profileId,
 * packageName, qualifiedName.
 */
public final class ArtifactId implements Comparable<ArtifactId> {
	private static final Comparator<ArtifactId> ORDER = Comparator.comparing((ArtifactId a) -> a.profileId)
			.thenComparing(a -> a.packageName).thenComparing(a -> a.qualifiedName);

	private final String profileId;
	private final String packageName;
	private final String qualifiedName;

	public ArtifactId(String profileId, String packageName, String qualifiedName) {
		this.profileId = Objects.requireNonNull(profileId, "profileId");
		this.packageName = Objects.requireNonNull(packageName, "packageName");
		this.qualifiedName = Objects.requireNonNull(qualifiedName, "qualifiedName");
	}

	public String profileId() {
		return profileId;
	}

	public String packageName() {
		return packageName;
	}

	/** Integration Server node name such as {@code my.ns:myService}. */
	public String qualifiedName() {
		return qualifiedName;
	}

	@Override
	public int compareTo(ArtifactId o) {
		return ORDER.compare(this, o);
	}

	@Override
	public boolean equals(Object o) {
		if (this == o) {
			return true;
		}
		if (!(o instanceof ArtifactId)) {
			return false;
		}
		ArtifactId a = (ArtifactId) o;
		return profileId.equals(a.profileId) && packageName.equals(a.packageName)
				&& qualifiedName.equals(a.qualifiedName);
	}

	@Override
	public int hashCode() {
		return Objects.hash(profileId, packageName, qualifiedName);
	}

	@Override
	public String toString() {
		return packageName + "/" + qualifiedName;
	}
}
