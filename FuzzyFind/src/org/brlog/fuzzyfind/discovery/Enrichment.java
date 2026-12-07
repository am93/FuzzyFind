package org.brlog.fuzzyfind.discovery;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import org.brlog.fuzzyfind.connector.ScheduledTask;
import org.brlog.fuzzyfind.model.ArtifactId;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.ArtifactType;

/** Optional detail fetched once per scan and merged into the records while packages are scanned. */
final class Enrichment {
	static final Enrichment NONE = new Enrichment(Collections.emptyMap(), Collections.emptyMap(),
			Collections.emptyList());

	private final Map<String, Map<String, String>> triggers;
	private final Map<String, Map<String, String>> connections;
	private final List<ScheduledTask> pendingTasks;

	Enrichment(Map<String, Map<String, String>> triggers, Map<String, Map<String, String>> connections,
			List<ScheduledTask> tasks) {
		this.triggers = triggers;
		this.connections = connections;
		this.pendingTasks = new ArrayList<>(tasks);
	}

	/** Adds trigger / connection attributes to a matching record. */
	ArtifactRecord apply(ArtifactRecord r) {
		Map<String, String> attrs = null;
		if (r.type().equals(ArtifactType.TRIGGER)) {
			attrs = triggers.get(r.id().qualifiedName());
		} else if (r.type().equals(ArtifactType.ADAPTER_CONNECTION)) {
			attrs = connections.get(r.id().qualifiedName());
		}
		if (attrs == null || attrs.isEmpty()) {
			return r;
		}
		ArtifactRecord.Builder b = r.toBuilder();
		attrs.forEach(b::extra);
		return b.build();
	}

	/** Schedule records for tasks whose service is among {@code records}; each task is attributed once. */
	List<ArtifactRecord> scheduleRecordsFor(String profileId, String packageName, List<ArtifactRecord> records) {
		if (pendingTasks.isEmpty()) {
			return Collections.emptyList();
		}
		java.util.Set<String> names = new java.util.HashSet<>();
		for (ArtifactRecord r : records) {
			names.add(r.id().qualifiedName());
		}
		List<ArtifactRecord> out = new ArrayList<>();
		for (Iterator<ScheduledTask> it = pendingTasks.iterator(); it.hasNext();) {
			ScheduledTask t = it.next();
			if (t.service().isEmpty() || !names.contains(t.service())) {
				continue;
			}
			it.remove();
			int colon = t.service().indexOf(':');
			String shortName = colon >= 0 ? t.service().substring(colon + 1) : t.service();
			String label = shortName + " (scheduled" + (t.type().isEmpty() ? "" : " " + t.type()) + ")";
			ArtifactRecord.Builder b = ArtifactRecord
					.builder(new ArtifactId(profileId, packageName, "schedule:" + t.oid()), shortName)
					.type(ArtifactType.SCHEDULE).displayName(label).description(t.description())
					.extra("oid", t.oid()).extra("service", t.service());
			if (!t.type().isEmpty()) {
				b.extra("scheduleType", t.type());
			}
			if (!t.state().isEmpty()) {
				b.extra("state", t.state());
			}
			out.add(b.build());
		}
		return out;
	}

	/** Tasks that no scanned package contained. */
	int unattributed() {
		return pendingTasks.size();
	}
}
