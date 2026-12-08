package org.brlog.fuzzyfind.connector;

import java.util.Collection;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

import org.brlog.fuzzyfind.model.ArtifactType;

/**
 * Collects, for one node listing, the distinct (node_type, svc_type, svc_subtype[, node_subtype]) combinations with
 * counts and the resulting type, plus the distinct sets of key names of the item objects. Rendered into the scan
 * trace so that a type mismatch with a real server can be settled from a single trace.
 */
public final class TypeSurvey {
	private static final int MAX_LINES = 40;

	private final Map<String, int[]> combos = new TreeMap<>();
	private final Map<String, int[]> keySets = new TreeMap<>();
	private int items;
	private int folders;

	void add(Collection<?> keys, String nodeType, String nodeSubType, String svcType, String svcSubType, ArtifactType type) {
		if (type.equals(ArtifactType.FOLDER)) {
			folders++;
		} else {
			items++;
		}
		StringBuilder c = new StringBuilder("(node_type=").append(nodeType == null ? "-" : nodeType);
		c.append(", svc_type=").append(svcType == null ? "-" : svcType);
		c.append(", svc_subtype=").append(svcSubType == null ? "-" : svcSubType);
		if (nodeSubType != null) {
			c.append(", node_subtype=").append(nodeSubType);
		}
		c.append(") -> ").append(type.displayName());
		combos.computeIfAbsent(c.toString(), k -> new int[1])[0]++;
		String ks = keys == null ? "(plain string)" : new TreeSet<>(keys.stream().map(String::valueOf).toList()).toString();
		keySets.computeIfAbsent(ks, k -> new int[1])[0]++;
	}

	/** Adds the counts of another survey (used to accumulate the getNode answers of one scan). */
	void merge(TypeSurvey o) {
		items += o.items;
		folders += o.folders;
		for (Map.Entry<String, int[]> e : o.combos.entrySet()) {
			combos.computeIfAbsent(e.getKey(), k -> new int[1])[0] += e.getValue()[0];
		}
		for (Map.Entry<String, int[]> e : o.keySets.entrySet()) {
			keySets.computeIfAbsent(e.getKey(), k -> new int[1])[0] += e.getValue()[0];
		}
	}

	public int items() {
		return items;
	}

	/** Item (non folder) count; the trace only keeps a survey of a listing that has items. */
	public boolean hasItems() {
		return items > 0;
	}

	/** Multi-line text, bounded. */
	public String render() {
		StringBuilder sb = new StringBuilder("type survey of this listing (").append(items).append(" items, ")
				.append(folders).append(" folders):");
		int n = 0;
		for (Map.Entry<String, int[]> e : combos.entrySet()) {
			if (n++ >= MAX_LINES) {
				sb.append("\n    ... more combinations");
				break;
			}
			sb.append("\n    ").append(e.getKey()).append(" x").append(e.getValue()[0]);
		}
		n = 0;
		for (Map.Entry<String, int[]> e : keySets.entrySet()) {
			if (n++ >= 8) {
				sb.append("\n    ... more key sets");
				break;
			}
			sb.append("\n    item keys ").append(e.getKey()).append(" x").append(e.getValue()[0]);
		}
		return sb.toString();
	}
}
