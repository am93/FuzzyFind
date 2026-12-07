package org.brlog.fuzzyfind.tests.search;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;

import org.brlog.fuzzyfind.index.ArtifactIndex;
import org.brlog.fuzzyfind.model.ArtifactId;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.ArtifactType;
import org.brlog.fuzzyfind.model.PackageInfo;

/** Test helpers shared by the search and index tests (not a test class itself). */
public final class SearchFixtures {

	private SearchFixtures() {
	}

	public static ArtifactRecord rec(String profile, String pkg, String ns, String name, ArtifactType type,
			String description) {
		String qn = ns.isEmpty() ? name : ns + ":" + name;
		return ArtifactRecord.builder(new ArtifactId(profile, pkg, qn), name).namespace(ns).type(type)
				.description(description).build();
	}

	public static ArtifactRecord rec(String pkg, String ns, String name) {
		return rec("p1", pkg, ns, name, ArtifactType.SERVICE_FLOW, "");
	}

	/** Simple immutable in-memory index (sorted by natural order). */
	public static ArtifactIndex index(String profile, List<ArtifactRecord> records) {
		List<ArtifactRecord> sorted = new ArrayList<>(records);
		Collections.sort(sorted);
		return new ArtifactIndex() {
			@Override
			public String profileId() {
				return profile;
			}

			@Override
			public int size() {
				return sorted.size();
			}

			@Override
			public Optional<ArtifactRecord> get(ArtifactId id) {
				return sorted.stream().filter(r -> r.id().equals(id)).findFirst();
			}

			@Override
			public List<PackageInfo> packages() {
				return List.of();
			}

			@Override
			public Iterator<ArtifactRecord> iterator() {
				return sorted.iterator();
			}
		};
	}
}
