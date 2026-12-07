package org.brlog.fuzzyfind.search;

/** Which text of a record a {@link MatchRange} refers to. */
public enum MatchField {
	/** {@code ArtifactRecord.displayName()}. */
	NAME,
	/** {@code ArtifactId.qualifiedName()}. */
	QUALIFIED_NAME,
	DESCRIPTION,
	/** {@code ArtifactId.packageName()}. */
	PACKAGE
}
