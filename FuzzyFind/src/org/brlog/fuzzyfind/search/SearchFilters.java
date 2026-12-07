package org.brlog.fuzzyfind.search;

import java.util.Collection;
import java.util.Set;
import java.util.TreeSet;

import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.ArtifactType;

/** Factories for the standard filters. */
public final class SearchFilters {
	public static final String TYPES = "types";
	public static final String PACKAGES = "packages";
	public static final String NAMESPACE_PREFIX = "namespacePrefix";
	public static final String PROFILE = "profile";

	private SearchFilters() {
	}

	/** Record type must be one of {@code types} (compared by id). */
	public static SearchFilter types(Collection<ArtifactType> types) {
		final Set<String> ids = new TreeSet<>();
		for (ArtifactType t : types) {
			ids.add(t.id());
		}
		return new SearchFilter() {
			@Override
			public String id() {
				return TYPES;
			}

			@Override
			public boolean accepts(ArtifactRecord r) {
				return ids.contains(r.type().id());
			}
		};
	}

	/** Record's package must be one of {@code packageNames}. */
	public static SearchFilter packages(Collection<String> packageNames) {
		final Set<String> names = new TreeSet<>(packageNames);
		return new SearchFilter() {
			@Override
			public String id() {
				return PACKAGES;
			}

			@Override
			public boolean accepts(ArtifactRecord r) {
				return names.contains(r.id().packageName());
			}
		};
	}

	/**
	 * Namespace (or the record's own folder namespace) must equal the prefix or start with {@code prefix + "."}.
	 * Empty prefix accepts all.
	 */
	public static SearchFilter namespacePrefix(String prefix) {
		final String p = prefix == null ? "" : prefix.trim();
		return new SearchFilter() {
			@Override
			public String id() {
				return NAMESPACE_PREFIX;
			}

			@Override
			public boolean accepts(ArtifactRecord r) {
				if (p.isEmpty()) {
					return true;
				}
				String ns = r.namespace();
				return ns.equals(p) || ns.startsWith(p + ".");
			}
		};
	}

	/** Restricts to one server profile. */
	public static SearchFilter profile(String profileId) {
		final String pid = profileId;
		return new SearchFilter() {
			@Override
			public String id() {
				return PROFILE;
			}

			@Override
			public boolean accepts(ArtifactRecord r) {
				return r.id().profileId().equals(pid);
			}

			@Override
			public boolean appliesToProfile(String other) {
				return other.equals(pid);
			}
		};
	}
}
