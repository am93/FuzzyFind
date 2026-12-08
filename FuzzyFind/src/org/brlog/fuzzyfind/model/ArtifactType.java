package org.brlog.fuzzyfind.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Kind of an Integration Server artifact. Extensible: a type is identified by a stable string id
 * (the persisted form); built-in types are registered as constants and new ones may be added with
 * {@link #register(String, String, String)}. Equality is by id only.
 *
 * <p>Ids that are not registered are <em>preserved</em>: {@link #of(String)} returns a placeholder type carrying the
 * unknown id (so an index written by a newer version round-trips), with a generic icon key. Such placeholders are
 * not added to the registry.
 */
public final class ArtifactType implements Comparable<ArtifactType> {

	/** Icon key used by types that have no dedicated icon. The UI maps icon keys to images. */
	public static final String GENERIC_ICON_KEY = "generic";

	/** Id prefix of dynamic types; no registered id starts with it. */
	public static final String DYNAMIC_PREFIX = "other:";

	// Must be declared before the constants below (static initialisation order).
	private static final Map<String, ArtifactType> REGISTRY = new ConcurrentHashMap<>();

	// Display names follow the names Designer uses. Ids are persisted: never change them.
	public static final ArtifactType SERVICE_FLOW = register("service.flow", "Flow Service", "service-flow");
	public static final ArtifactType SERVICE_JAVA = register("service.java", "Java Service", "service-java");
	public static final ArtifactType SERVICE_ADAPTER = register("service.adapter", "Adapter Service", "service-adapter");
	public static final ArtifactType SERVICE_XSLT = register("service.xslt", "XSLT Service", "service-xslt");
	public static final ArtifactType SERVICE_CLOUD = register("service.cloud", "Cloud Service", "service-cloud");
	public static final ArtifactType SERVICE_WS_CONNECTOR = register("service.wsconnector", "Web Service Connector",
			"webservice-connector");
	public static final ArtifactType SERVICE_OTHER = register("service.other", "Service", "service");
	public static final ArtifactType DOCUMENT_TYPE = register("document.type", "Document Type", "document-type");
	public static final ArtifactType SPECIFICATION = register("specification", "Specification", "specification");
	public static final ArtifactType SCHEMA_XML = register("schema.xml", "XML Schema", "schema-xml");
	public static final ArtifactType SCHEMA_FLATFILE = register("schema.flatfile", "Flat File Schema", "schema-flatfile");
	public static final ArtifactType SCHEMA_FLATFILE_DICTIONARY = register("schema.flatfile.dictionary",
			"Flat File Dictionary", "schema-flatfile");
	public static final ArtifactType SCHEMA_JSON = register("schema.json", "JSON Schema", "schema-json");
	public static final ArtifactType ADAPTER_CONNECTION = register("adapter.connection", "Adapter Connection", "adapter-connection");
	public static final ArtifactType ADAPTER_NOTIFICATION = register("adapter.notification", "Adapter Notification", "adapter-notification");
	public static final ArtifactType ADAPTER_LISTENER = register("adapter.listener", "Adapter Listener", "adapter-listener");
	public static final ArtifactType TRIGGER = register("trigger", "Trigger", "trigger");
	public static final ArtifactType WS_DESCRIPTOR = register("webservice.descriptor", "Web Service Descriptor",
			"webservice-descriptor");
	public static final ArtifactType REST_DESCRIPTOR = register("rest.descriptor", "REST API Descriptor", "rest-descriptor");
	public static final ArtifactType REST_RESOURCE = register("rest.resource", "REST Resource", "rest-resource");
	public static final ArtifactType SCHEDULE = register("schedule", "Scheduled Task", "schedule");
	public static final ArtifactType FOLDER = register("folder", "Folder", "folder");
	/** Only for an item that reported no type information at all (never for an unrecognised but reported type). */
	public static final ArtifactType UNKNOWN = register("unknown", "Unclassified", GENERIC_ICON_KEY);

	private final String id;
	private final String displayName;
	private final String iconKey;

	private ArtifactType(String id, String displayName, String iconKey) {
		this.id = id;
		this.displayName = displayName;
		this.iconKey = iconKey;
	}

	/**
	 * Registers (or replaces the display data of) a type.
	 *
	 * @throws IllegalArgumentException if {@code id} is null or blank
	 */
	public static ArtifactType register(String id, String displayName, String iconKey) {
		String key = requireId(id);
		ArtifactType t = new ArtifactType(key, displayName == null || displayName.isBlank() ? key : displayName,
				iconKey == null || iconKey.isBlank() ? GENERIC_ICON_KEY : iconKey);
		REGISTRY.put(key, t);
		return t;
	}

	/** Registered type with this id, if any. */
	public static Optional<ArtifactType> find(String id) {
		return id == null ? Optional.empty() : Optional.ofNullable(REGISTRY.get(id.trim()));
	}

	/**
	 * Lookup by id. A null or blank id gives {@link #UNKNOWN}; a dynamic id ({@link #DYNAMIC_PREFIX}, see
	 * {@link NodeTypeMapping#dynamicType}) is decoded into its humanised display name; any other unregistered id gives
	 * a placeholder that preserves the id (display name = id, generic icon).
	 */
	public static ArtifactType of(String id) {
		if (id == null || id.isBlank()) {
			return UNKNOWN;
		}
		String key = id.trim();
		ArtifactType t = REGISTRY.get(key);
		if (t != null) {
			return t;
		}
		if (key.startsWith(DYNAMIC_PREFIX)) {
			return NodeTypeMapping.dynamicFromId(key);
		}
		return new ArtifactType(key, key, GENERIC_ICON_KEY);
	}

	/** Creates an unregistered type (used for dynamic types derived from raw server values). */
	static ArtifactType unregistered(String id, String displayName) {
		return new ArtifactType(id, displayName, GENERIC_ICON_KEY);
	}

	/** True for a type derived from raw server values that the mapping table does not know. */
	public boolean isDynamic() {
		return id.startsWith(DYNAMIC_PREFIX);
	}

	/** Snapshot of all registered types sorted by id. */
	public static List<ArtifactType> values() {
		List<ArtifactType> l = new ArrayList<>(REGISTRY.values());
		Collections.sort(l);
		return Collections.unmodifiableList(l);
	}

	private static String requireId(String id) {
		if (id == null || id.isBlank()) {
			throw new IllegalArgumentException("ArtifactType id must not be blank");
		}
		return id.trim();
	}

	/** Stable persisted identifier. */
	public String id() {
		return id;
	}

	public String displayName() {
		return displayName;
	}

	/** Key the UI maps to an image; never null. */
	public String iconKey() {
		return iconKey;
	}

	/** True if this id is in the registry (false for preserved unknown ids). */
	public boolean isRegistered() {
		return REGISTRY.containsKey(id);
	}

	@Override
	public int compareTo(ArtifactType o) {
		return id.compareTo(o.id);
	}

	@Override
	public boolean equals(Object o) {
		return this == o || (o instanceof ArtifactType && ((ArtifactType) o).id.equals(id));
	}

	@Override
	public int hashCode() {
		return Objects.hash(id);
	}

	@Override
	public String toString() {
		return id;
	}
}
