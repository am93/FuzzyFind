package org.brlog.fuzzyfind.connector;

import java.util.List;
import java.util.Map;

/**
 * Optional capability of an {@link IsConnector}: extra read-only listings that are not part of the namespace
 * browsing contract. Every method may fail independently; callers treat failures as "not available" and continue.
 * Keys of the returned maps are qualified node names ({@code ns:name}); values are attribute maps copied into
 * {@code ArtifactRecord.extra}.
 */
public interface IsEnrichmentSource {
	/** Trigger state per trigger (report service). */
	Map<String, Map<String, String>> triggerDetails(CancellationToken cancel) throws ConnectorException;

	/** Scheduled user tasks. */
	List<ScheduledTask> scheduledTasks(CancellationToken cancel) throws ConnectorException;

	/** Adapter connection state per connection node. */
	Map<String, Map<String, String>> adapterConnectionDetails(CancellationToken cancel) throws ConnectorException;
}
