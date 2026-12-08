package org.brlog.fuzzyfind.ui.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.brlog.fuzzyfind.exclusion.PackageExclusions;
import org.brlog.fuzzyfind.index.ArtifactIndex;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.ArtifactType;
import org.brlog.fuzzyfind.model.PackageInfo;

/** Values (folders excluded) offered by the Type / Package / Namespace filters, derived from the LOCAL index only. */
public final class FilterOptions {
	private final List<ArtifactType> types;
	private final List<String> packages;
	private final List<String> namespaces;
	private final int itemCount;

	private FilterOptions(List<ArtifactType> types, List<String> packages, List<String> namespaces, int itemCount) {
		this.types = types;
		this.packages = packages;
		this.namespaces = namespaces;
		this.itemCount = itemCount;
	}

	public static FilterOptions empty() {
		return new FilterOptions(List.of(), List.of(), List.of(), 0);
	}

	/** One pass over the index; top-level namespace segments are offered, deeper ones are typed by hand. */
	public static FilterOptions from(ArtifactIndex index) {
		return from(index, PackageExclusions.none());
	}

	/** As {@link #from(ArtifactIndex)}, leaving out items and package names of excluded packages (view-level filter). */
	public static FilterOptions from(ArtifactIndex index, PackageExclusions exclusions) {
		TreeMap<String, ArtifactType> types = new TreeMap<>();
		Set<String> packages = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
		Set<String> ns = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
		for (PackageInfo p : index.packages()) {
			if (!exclusions.isExcluded(p.name())) {
				packages.add(p.name());
			}
		}
		int items = 0;
		for (ArtifactRecord r : index) {
			if (!ItemFilter.isItem(r)) {
				continue; // folders are not items: no type choice, no namespace choice, not counted
			}
			if (exclusions.isExcluded(r.id().packageName())) {
				continue; // hidden at once; the next scan or a purge removes it from the cache
			}
			items++;
			types.putIfAbsent(r.type().id(), r.type());
			packages.add(r.id().packageName());
			String n = r.namespace();
			if (!n.isEmpty()) {
				int dot = n.indexOf('.');
				ns.add(dot < 0 ? n : n.substring(0, dot));
			}
		}
		List<ArtifactType> tl = new ArrayList<>(types.values());
		tl.sort((a, b) -> a.displayName().compareToIgnoreCase(b.displayName()));
		return new FilterOptions(Collections.unmodifiableList(tl), Collections.unmodifiableList(new ArrayList<>(packages)),
				Collections.unmodifiableList(new ArrayList<>(ns)), items);
	}

	/** Number of indexed items (folders excluded). */
	public int itemCount() {
		return itemCount;
	}

	public List<ArtifactType> types() {
		return types;
	}

	public List<String> packages() {
		return packages;
	}

	/** Top-level namespace segments. */
	public List<String> namespaces() {
		return namespaces;
	}
}
