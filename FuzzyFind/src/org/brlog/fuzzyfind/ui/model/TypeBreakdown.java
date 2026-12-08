package org.brlog.fuzzyfind.ui.model;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.brlog.fuzzyfind.index.ArtifactIndex;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.ArtifactType;

/** Item count per type of an index (folders counted separately); pure, one pass, no server calls. */
public final class TypeBreakdown {
	private final List<Map.Entry<ArtifactType, Integer>> rows;
	private final int items;
	private final int folders;
	private final int dynamicTypes;
	private final int dynamicItems;
	private final int unclassifiedItems;

	private TypeBreakdown(List<Map.Entry<ArtifactType, Integer>> rows, int items, int folders) {
		this.rows = rows;
		this.items = items;
		this.folders = folders;
		int dt = 0;
		int di = 0;
		int un = 0;
		for (Map.Entry<ArtifactType, Integer> e : rows) {
			if (e.getKey().isDynamic()) {
				dt++;
				di += e.getValue();
			} else if (e.getKey().equals(ArtifactType.UNKNOWN)) {
				un += e.getValue();
			}
		}
		this.dynamicTypes = dt;
		this.dynamicItems = di;
		this.unclassifiedItems = un;
	}

	public static TypeBreakdown of(ArtifactIndex index) {
		Map<ArtifactType, Integer> counts = new HashMap<>();
		int items = 0;
		int folders = 0;
		if (index != null) {
			for (ArtifactRecord r : index) {
				if (!ItemFilter.isItem(r)) {
					folders++;
					continue;
				}
				items++;
				counts.merge(r.type(), 1, Integer::sum);
			}
		}
		List<Map.Entry<ArtifactType, Integer>> rows = new ArrayList<>(counts.entrySet());
		rows.sort((a, b) -> {
			int c = Integer.compare(b.getValue(), a.getValue());
			return c != 0 ? c : a.getKey().displayName().compareToIgnoreCase(b.getKey().displayName());
		});
		return new TypeBreakdown(rows, items, folders);
	}

	public int items() {
		return items;
	}

	/** Lines of the form {@code Flow Service: 120}, most frequent first, then a summary of dynamic types. */
	public List<String> lines() {
		List<String> l = new ArrayList<>();
		for (Map.Entry<ArtifactType, Integer> e : rows) {
			ArtifactType t = e.getKey();
			l.add(t.displayName() + ": " + e.getValue() + (t.isDynamic() ? "  [unmapped, id " + t.id() + "]" : "")); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
		}
		l.add("Items: " + items + ", folders (not items): " + folders); //$NON-NLS-1$ //$NON-NLS-2$
		l.add("Unmapped (dynamic) types: " + dynamicTypes + " covering " + dynamicItems + " item(s)"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		l.add("Unclassified (no type information from the server): " + unclassifiedItems + " item(s)"); //$NON-NLS-1$ //$NON-NLS-2$
		return l;
	}
}
