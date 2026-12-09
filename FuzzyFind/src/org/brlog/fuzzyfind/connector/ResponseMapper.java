package org.brlog.fuzzyfind.connector;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.brlog.fuzzyfind.model.ArtifactId;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.ArtifactType;
import org.brlog.fuzzyfind.model.NodeTypeMapping;
import org.brlog.fuzzyfind.model.PackageInfo;

/**
 * Tolerant mapping of Integration Server JSON responses to the FuzzyFind model.
 *
 * <p><b>ASSUMED, verify against a real IS 11.1.</b> Every assumption about response shapes lives in THIS class and
 * nowhere else (see {@code docs/IS-API.md}). No public sample of the {@code wm.server.packages:packageList} or
 * {@code wm.server.ns:getNodeList} output could be found while writing this, so the parser accepts several plausible
 * shapes and ignores unknown fields:
 * <ul>
 * <li>A1 package list: an array, or an object holding an array under {@code packages|packageList|package|list|value|items};
 * items are strings or objects with the name under {@code name|packageName|package|pkg|pkgName}.</li>
 * <li>A2 package flags: {@code enabled|isEnabled|status}; a missing flag means enabled; version under
 * {@code version|packageVersion}; description under {@code description|comment|desc}.</li>
 * <li>A3 node list: arrays under {@code nodeList|nodes|node|children|ifc|ifcs|interfaces|folders|services|documents|list|items|results}
 * (all present keys are merged); items are strings or objects, name under
 * {@code node_nsName|nsName|qualifiedName|fullName|node_name|name}.</li>
 * <li>A4 type fields (spelling tolerant: case and underscores ignored, object values unwrapped): node type
 * {@code node_type|nodeType} (else plain {@code type}), service type {@code svc_type|svcType|serviceType}, service sub
 * type {@code svc_subtype|svcSubType}, node sub type {@code node_subtype|nodeSubType|subType}. The raw strings are
 * kept in {@code extra}: {@code rawType}, {@code rawSubType} (= service type, legacy name), {@code svcSubType},
 * {@code nodeSubType}. {@code getNodeList} itself reports only nodeType, svcType and svcSubType (CONFIRMED).</li>
 * <li>A5 the type is derived from the combination of these values by {@link NodeTypeMapping} (documented table with
 * evidence levels); unmapped combinations become dynamic types named after the raw values, never a bare Unknown.</li>
 * <li>A6 comment/description under {@code node_comment|comment|description|desc}; last modified under
 * {@code lastModified|node_lastmodified|modified|timestamp|lastChanged} (epoch seconds/millis or ISO-8601).</li>
 * <li>A7 error bodies: an object with {@code $error} (or a string {@code error}) and no list keys is an error;
 * text containing access/permission/ACL/authoriz/denied wording is classified FORBIDDEN, anything else PROTOCOL.</li>
 * <li>A8 trigger report: array under {@code triggers|triggerList|report|list}, name under
 * {@code triggerName|name|trigger}.</li>
 * <li>A9 adapter connections: {@code resourceDomainValues[].values[]} (seen in a third party client) or arrays under
 * {@code connections|resources|values|list}; name under {@code name|connectionName|alias}.</li>
 * <li>A10 scheduler: arrays under {@code tasks|extTasks|taskList|list}; oid under {@code oid|taskID|taskId|id}; service
 * under {@code service|serviceName|name}.</li>
 * <li>A12 unknown shape: a non-empty JSON object without any known list key (or a JSON scalar) for a package or node
 * list is a PROTOCOL error, not an empty list.</li>
 * <li>A11 relative names: a folder item whose name does not start with the listed namespace is joined as
 * {@code namespace.name} (unless it came from a fully-qualified key such as {@code node_nsName} and contains a dot);
 * a leaf without ':' is joined as {@code namespace:name}.</li>
 * <li>A8b folder = type {@code interface} (also folder, ifc, namespace, or any value containing "interface" or
 * "folder", also when the type is an object); an entry without any type and without ':' in its name is a folder;
 * every other type is an item (unmapped types become dynamic types, raw type preserved).</li>
 * </ul>
 */
public final class ResponseMapper {
	private static final String[] PACKAGE_LIST_KEYS = { "packages", "packageList", "package", "list", "value", "items" };
	private static final String[] PACKAGE_NAME_KEYS = { "name", "packageName", "package", "pkg", "pkgName" };
	private static final String[] NODE_LIST_KEYS = { "nodeList", "nodes", "node", "children", "ifc", "ifcs", "interfaces",
			"folders", "services", "documents", "list", "items", "results" };
	private static final String[] NODE_NAME_KEYS = { "node_nsName", "nsName", "qualifiedName", "fullName", "node_name",
			"name" };
	private static final String[] FQ_NAME_KEYS = { "node_nsName", "nsName", "qualifiedName", "fullName" };
	private static final String[] COMMENT_KEYS = { "node_comment", "comment", "description", "desc" };
	private static final String[] MODIFIED_KEYS = { "lastModified", "node_lastmodified", "modified", "timestamp",
			"lastChanged" };
	private static final int MAX_ATTR_VALUE = 200;
	private static final int MAX_RAW_VALUE = 100;
	private static final int MAX_ATTRS = 12;

	private ResponseMapper() {
	}

	// ---------------------------------------------------------------- packages

	public static List<PackageInfo> packages(Object root) throws ConnectorException {
		checkError(root, PACKAGE_LIST_KEYS);
		requireKnownShape(root, "package list", PACKAGE_LIST_KEYS);
		List<PackageInfo> out = new ArrayList<>();
		for (Object item : listItems(root, PACKAGE_LIST_KEYS)) {
			String name;
			String desc = "";
			boolean enabled = true;
			String version = null;
			Long modified = null;
			if (item instanceof Map) {
				Map<?, ?> m = (Map<?, ?>) item;
				name = text(m, PACKAGE_NAME_KEYS);
				desc = text(m, COMMENT_KEYS);
				enabled = flag(first(m, "enabled", "isEnabled", "status"), true);
				version = emptyToNull(text(m, "version", "packageVersion"));
				modified = time(first(m, MODIFIED_KEYS));
			} else {
				name = scalar(item);
			}
			if (name == null || name.isBlank()) {
				continue;
			}
			out.add(new PackageInfo(name.trim(), desc, enabled, version, modified));
		}
		return out;
	}

	// ---------------------------------------------------------------- package contents (fallback)

	/**
	 * A9b {@code wm.server.packages:packageInfo}: {@code services} is a flat string array of {@code a.b:svc} names (an
	 * array of objects with a name under {@code name|node_nsName|nsName} is tolerated). A body without a
	 * {@code services} key is a PROTOCOL error (not an empty package).
	 */
	public static List<String> packageServices(Object root) throws ConnectorException {
		checkError(root, "services");
		if (!(root instanceof Map) || !((Map<?, ?>) root).containsKey("services")) {
			throw new ConnectorException(ConnectorException.ErrorKind.PROTOCOL,
					"Unrecognised response shape for the package info (no 'services')");
		}
		Object v = ((Map<?, ?>) root).get("services");
		List<String> out = new ArrayList<>();
		if (v instanceof List) {
			for (Object o : (List<?>) v) {
				String n = o instanceof Map ? textDeep((Map<?, ?>) o, "node_nsName", "nsName", "name") : scalar(o);
				if (n != null && !n.isBlank()) {
					out.add(n.trim());
				}
			}
		} else if (v != null) {
			String n = scalar(v);
			if (n != null && !n.isBlank()) {
				out.add(n.trim());
			}
		}
		return out;
	}

	// ---------------------------------------------------------------- nodes

	/**
	 * @param namespace the listed folder ("" for the package root); used to resolve relative names
	 */
	public static List<ArtifactRecord> nodes(Object root, String profileId, String packageName, String namespace)
			throws ConnectorException {
		return nodes(root, profileId, packageName, namespace, null);
	}

	/** @param survey optional collector of the raw type values / key names seen (for the scan trace) */
	public static List<ArtifactRecord> nodes(Object root, String profileId, String packageName, String namespace,
			TypeSurvey survey) throws ConnectorException {
		checkError(root, NODE_LIST_KEYS);
		requireKnownShape(root, "node list", NODE_LIST_KEYS, NODE_NAME_KEYS);
		List<ArtifactRecord> out = new ArrayList<>();
		String ns = namespace == null ? "" : namespace;
		if (root instanceof Map) {
			Map<?, ?> m = (Map<?, ?>) root;
			boolean anyKey = false;
			for (String k : NODE_LIST_KEYS) {
				if (!m.containsKey(k)) {
					continue;
				}
				Object v = m.get(k);
				if (v == null) {
					anyKey = true;
					continue;
				}
				anyKey = true;
				String hint = hintFor(k);
				if (v instanceof List) {
					for (Object it : (List<?>) v) {
						addNode(out, it, hint, profileId, packageName, ns, null, survey);
					}
				} else if (v instanceof Map && !hasKey((Map<?, ?>) v, NODE_NAME_KEYS)) {
					// map of name -> node
					for (Map.Entry<?, ?> e : ((Map<?, ?>) v).entrySet()) {
						addNode(out, e.getValue(), hint, profileId, packageName, ns, String.valueOf(e.getKey()), survey);
					}
				} else {
					addNode(out, v, hint, profileId, packageName, ns, null, survey);
				}
			}
			if (!anyKey && hasKey(m, NODE_NAME_KEYS)) {
				addNode(out, m, null, profileId, packageName, ns, null, survey);
			}
		} else if (root instanceof List) {
			for (Object it : (List<?>) root) {
				addNode(out, it, null, profileId, packageName, ns, null, survey);
			}
		}
		return out;
	}

	/** Maps the result of a single node lookup ({@code node} object or the object itself). */
	public static Optional<ArtifactRecord> node(Object root, String profileId, String packageName, String qualifiedName)
			throws ConnectorException {
		return node(root, profileId, packageName, qualifiedName, null);
	}

	/** @param survey optional collector of the raw type values seen (for the scan trace) */
	public static Optional<ArtifactRecord> node(Object root, String profileId, String packageName, String qualifiedName,
			TypeSurvey survey) throws ConnectorException {
		checkError(root, NODE_LIST_KEYS);
		Object n = root;
		if (root instanceof Map && ((Map<?, ?>) root).containsKey("node")) {
			n = ((Map<?, ?>) root).get("node"); // JSON null / non-object: the server has no such node
		}
		if (!(n instanceof Map) || ((Map<?, ?>) n).isEmpty()) {
			return Optional.empty();
		}
		int colon = qualifiedName.indexOf(':');
		String ns = colon >= 0 ? qualifiedName.substring(0, colon) : "";
		List<ArtifactRecord> l = new ArrayList<>();
		Map<Object, Object> copy = new LinkedHashMap<>((Map<?, ?>) n);
		if (!hasKey(copy, NODE_NAME_KEYS)) {
			copy.put("name", qualifiedName);
		}
		addNode(l, copy, null, profileId, packageName, ns, null, survey);
		return l.isEmpty() ? Optional.empty() : Optional.of(l.get(0));
	}

	private static String hintFor(String listKey) {
		switch (listKey) {
		case "ifc":
		case "ifcs":
		case "interfaces":
		case "folders":
			return "interface";
		case "services":
			return "service";
		case "documents":
			return "record";
		default:
			return null;
		}
	}

	private static void addNode(List<ArtifactRecord> out, Object item, String hint, String profileId,
			String packageName, String ns, String mapKey, TypeSurvey survey) {
		String rawName;
		boolean fqKey = false;
		String rawType = hint;
		String rawSub = null; // svc_type
		String rawSvcSub = null; // svc_subtype
		String rawNodeSub = null; // node_subtype
		String comment = "";
		Long modified = null;
		if (item instanceof Map) {
			Map<?, ?> m = (Map<?, ?>) item;
			rawName = textDeep(m, FQ_NAME_KEYS);
			fqKey = !rawName.isEmpty();
			if (rawName.isEmpty()) {
				rawName = textDeep(m, "node_name", "name");
			}
			if (rawName.isEmpty() && mapKey != null) {
				rawName = mapKey;
			}
			String[] tf = typeFields(m);
			if (tf[0] != null) {
				rawType = tf[0];
			}
			rawSub = tf[1];
			rawSvcSub = tf[2];
			rawNodeSub = tf[3];
			comment = text(m, COMMENT_KEYS);
			modified = time(first(m, MODIFIED_KEYS));
		} else {
			rawName = scalar(item);
		}
		if (rawName == null || rawName.isBlank()) {
			return;
		}
		rawName = rawName.trim();
		ArtifactType type = NodeTypeMapping.map(rawType, rawNodeSub, rawSub, rawSvcSub);
		if (rawType == null && rawSub == null && rawSvcSub == null && rawNodeSub == null && rawName.indexOf(':') < 0
				&& item instanceof Map) {
			// A8: an entry that reports no type at all and whose name has no ':' cannot be a leaf (every leaf name is
			// 'folder:name'): treat it as a folder so that the walk still descends into it.
			type = ArtifactType.FOLDER;
		}
		boolean folder = type.equals(ArtifactType.FOLDER);
		String qualified;
		String shortName;
		String parent;
		if (folder) {
			if (ns.isEmpty() || rawName.startsWith(ns + ".")) {
				qualified = rawName;
			} else if (fqKey && (rawName.equals(ns) || rawName.indexOf('.') >= 0)) {
				qualified = rawName; // trusted fully qualified name
			} else if (rawName.indexOf(':') >= 0) {
				qualified = rawName.substring(rawName.indexOf(':') + 1);
			} else {
				qualified = ns + "." + rawName;
			}
			int dot = qualified.lastIndexOf('.');
			shortName = dot >= 0 ? qualified.substring(dot + 1) : qualified;
			parent = dot >= 0 ? qualified.substring(0, dot) : "";
		} else {
			int colon = rawName.indexOf(':');
			if (colon >= 0) {
				qualified = rawName;
			} else {
				qualified = ns.isEmpty() ? rawName : ns + ":" + rawName;
			}
			int c = qualified.indexOf(':');
			shortName = c >= 0 ? qualified.substring(c + 1) : qualified;
			parent = c >= 0 ? qualified.substring(0, c) : "";
		}
		if (shortName.isEmpty()) {
			return;
		}
		ArtifactRecord.Builder b = ArtifactRecord.builder(new ArtifactId(profileId, packageName, qualified), shortName)
				.namespace(parent).parentFolder(parent).type(type).description(comment).lastModified(modified);
		// raw server values: shown in the details dialog and used to re-derive the type when an old index is loaded
		if (rawType != null) {
			b.extra("rawType", rawType);
		}
		if (rawSub != null) {
			b.extra("rawSubType", rawSub); // legacy key name; this is the service type (svc_type)
		}
		if (rawSvcSub != null) {
			b.extra("svcSubType", rawSvcSub);
		}
		if (rawNodeSub != null) {
			b.extra("nodeSubType", rawNodeSub);
		}
		if (survey != null && item instanceof Map) {
			survey.add(((Map<?, ?>) item).keySet(), rawType, rawNodeSub, rawSub, rawSvcSub, type);
		} else if (survey != null) {
			survey.add(null, rawType, rawNodeSub, rawSub, rawSvcSub, type);
		}
		out.add(b.build());
	}

	/**
	 * Type of a node from its raw type values; the table lives in {@link NodeTypeMapping}. {@code subType} is the
	 * service type ({@code flow}, {@code java}, ...).
	 */
	public static ArtifactType mapType(String rawType, String subType) {
		return NodeTypeMapping.map(rawType, null, subType, null);
	}

	/** @param subType2 service sub type ({@code svcSubType}) */
	public static ArtifactType mapType(String rawType, String subType, String subType2) {
		return NodeTypeMapping.map(rawType, null, subType, subType2);
	}

	/**
	 * The four type related values of a node object, tolerant to key spelling (case, underscores) and to object valued
	 * fields: {nodeType, svcType, svcSubType, nodeSubType}; null entries when absent. The value under
	 * {@code node_type|nodeType} wins over a plain {@code type}.
	 */
	static String[] typeFields(Map<?, ?> m) {
		String[] out = new String[4];
		String plainType = null;
		for (Map.Entry<?, ?> e : m.entrySet()) {
			String k = NodeTypeMapping.norm(String.valueOf(e.getKey()));
			int slot;
			switch (k) {
			case "nodetype":
				slot = 0;
				break;
			case "type":
				slot = 4;
				break;
			case "svctype":
			case "servicetype":
				slot = 1;
				break;
			case "svcsubtype":
			case "servicesubtype":
				slot = 2;
				break;
			case "nodesubtype":
			case "subtype":
				slot = 3;
				break;
			default:
				continue;
			}
			String v = emptyToNull(textOf(e.getValue()));
			if (v == null) {
				continue;
			}
			if (v.length() > MAX_RAW_VALUE) {
				v = v.substring(0, MAX_RAW_VALUE);
			}
			if (slot == 4) {
				plainType = plainType == null ? v : plainType;
			} else if (out[slot] == null || k.equals("nodetype") || k.equals("svctype") || k.equals("svcsubtype")
					|| k.equals("nodesubtype")) {
				out[slot] = v;
			}
		}
		if (out[0] == null) {
			out[0] = plainType;
		}
		return out;
	}

	private static String textOf(Object v) {
		if (v instanceof Map) {
			Map<?, ?> inner = (Map<?, ?>) v;
			for (String ik : new String[] { "name", "nsName", "value", "type", "$value", "string" }) {
				String s = scalar(inner.get(ik));
				if (s != null && !s.isEmpty()) {
					return s;
				}
			}
			return null;
		}
		return scalar(v);
	}

	// ---------------------------------------------------------------- enrichment

	public static Map<String, Map<String, String>> triggerDetails(Object root) throws ConnectorException {
		checkError(root, "triggers", "triggerList", "report", "list");
		Map<String, Map<String, String>> out = new LinkedHashMap<>();
		for (Object item : listItems(root, "triggers", "triggerList", "report", "list")) {
			if (item instanceof Map) {
				Map<?, ?> m = (Map<?, ?>) item;
				String name = text(m, "triggerName", "name", "trigger");
				if (!name.isEmpty()) {
					out.put(name, attributes(m, "trigger.", "triggerName", "name", "trigger"));
				}
			}
		}
		return out;
	}

	public static Map<String, Map<String, String>> adapterConnections(Object root) throws ConnectorException {
		checkError(root, "resourceDomainValues", "connections", "resources", "values", "list");
		Map<String, Map<String, String>> out = new LinkedHashMap<>();
		List<Object> items = new ArrayList<>();
		if (root instanceof Map && ((Map<?, ?>) root).get("resourceDomainValues") instanceof List) {
			for (Object d : (List<?>) ((Map<?, ?>) root).get("resourceDomainValues")) {
				if (d instanceof Map) {
					items.addAll(listItems(d, "values"));
				}
			}
		} else {
			items.addAll(listItems(root, "connections", "resources", "values", "list"));
		}
		for (Object item : items) {
			if (item instanceof Map) {
				Map<?, ?> m = (Map<?, ?>) item;
				String name = text(m, "name", "connectionName", "alias");
				if (!name.isEmpty()) {
					out.put(name, attributes(m, "connection.", "name", "connectionName", "alias"));
				}
			}
		}
		return out;
	}

	public static List<ScheduledTask> scheduledTasks(Object root) throws ConnectorException {
		checkError(root, "tasks", "extTasks", "taskList", "list");
		List<ScheduledTask> out = new ArrayList<>();
		for (Object item : listItems(root, "tasks", "extTasks", "taskList", "list")) {
			if (!(item instanceof Map)) {
				continue;
			}
			Map<?, ?> m = (Map<?, ?>) item;
			String oid = text(m, "oid", "taskID", "taskId", "id");
			if (oid.isEmpty()) {
				continue;
			}
			out.add(new ScheduledTask(oid, text(m, "service", "serviceName", "name"), text(m, "type", "schedType"),
					text(m, "description", "desc"), text(m, "state", "status")));
		}
		return out;
	}

	private static Map<String, String> attributes(Map<?, ?> m, String prefix, String... skipKeys) {
		Map<String, String> out = new LinkedHashMap<>();
		outer: for (Map.Entry<?, ?> e : m.entrySet()) {
			String k = String.valueOf(e.getKey());
			if (CredentialScrubber.isSensitiveKey(k)) {
				continue; // never store values of password / user / url / host like attributes
			}
			for (String s : skipKeys) {
				if (s.equals(k)) {
					continue outer;
				}
			}
			String v = scalar(e.getValue());
			if (v != null) {
				v = CredentialScrubber.scrub(v);
			}
			if (v != null && !v.isEmpty() && out.size() < MAX_ATTRS) {
				out.put(prefix + k, v.length() > MAX_ATTR_VALUE ? v.substring(0, MAX_ATTR_VALUE) : v);
			}
		}
		return out;
	}

	// ---------------------------------------------------------------- errors

	/**
	 * A12: a syntactically valid JSON body of an unknown shape (a proxy's or login page's JSON, a scalar, an object
	 * without any known list key) is a PROTOCOL error, never an empty list: an empty list would be indistinguishable
	 * from "this folder has no artifacts" and could wipe a good index. An empty object/array is accepted as empty.
	 */
	private static void requireKnownShape(Object root, String what, String[]... knownKeys) throws ConnectorException {
		if (root instanceof List) {
			return;
		}
		if (root instanceof Map) {
			Map<?, ?> m = (Map<?, ?>) root;
			if (m.isEmpty()) {
				return;
			}
			for (String[] keys : knownKeys) {
				if (hasKey(m, keys)) {
					return;
				}
			}
		}
		throw new ConnectorException(ConnectorException.ErrorKind.PROTOCOL,
				"Unrecognised response shape for the " + what + " (not an Integration Server answer?)");
	}

	/**
	 * A7: throws if the body is an error document. {@code listKeys} are the keys that mark a normal answer.
	 */
	static void checkError(Object root, String... listKeys) throws ConnectorException {
		if (!(root instanceof Map)) {
			return;
		}
		Map<?, ?> m = (Map<?, ?>) root;
		Object err = m.containsKey("$error") ? m.get("$error") : null;
		if (err == null && m.get("error") instanceof String && !hasKey(m, listKeys)) {
			err = m.get("error");
		}
		if (err == null) {
			return;
		}
		String msg = scalar(err);
		String type = scalar(m.get("$errorType"));
		String text = (type == null || type.isEmpty() ? "" : type + ": ") + (msg == null ? "" : msg);
		if (text.length() > MAX_ATTR_VALUE) {
			text = text.substring(0, MAX_ATTR_VALUE);
		}
		String low = text.toLowerCase(Locale.ROOT);
		boolean forbidden = low.contains("access") || low.contains("permission") || low.contains("acl")
				|| low.contains("authoriz") || low.contains("denied") || low.contains("forbidden");
		throw new ConnectorException(forbidden ? ConnectorException.ErrorKind.FORBIDDEN
				: ConnectorException.ErrorKind.PROTOCOL, "Server reported an error: " + text);
	}

	// ---------------------------------------------------------------- JSON helpers

	private static List<Object> listItems(Object root, String... keys) {
		List<Object> out = new ArrayList<>();
		if (root instanceof List) {
			out.addAll((List<?>) root);
		} else if (root instanceof Map) {
			Map<?, ?> m = (Map<?, ?>) root;
			for (String k : keys) {
				Object v = m.get(k);
				if (v instanceof List) {
					out.addAll((List<?>) v);
				}
			}
			if (out.isEmpty()) {
				// the object may be a map of name -> info
				return out;
			}
		}
		return out;
	}

	private static boolean hasKey(Map<?, ?> m, String... keys) {
		for (String k : keys) {
			if (m.containsKey(k)) {
				return true;
			}
		}
		return false;
	}

	private static Object first(Map<?, ?> m, String... keys) {
		for (String k : keys) {
			Object v = m.get(k);
			if (v != null) {
				return v;
			}
		}
		return null;
	}

	private static String text(Map<?, ?> m, String... keys) {
		for (String k : keys) {
			String v = scalar(m.get(k));
			if (v != null && !v.isEmpty()) {
				return v;
			}
		}
		return "";
	}

	/**
	 * Like {@link #text} but also accepts an object-valued field (a serialised NSType / NSName) by looking inside it
	 * for a scalar under {@code name|nsName|value|type|$value|string}.
	 */
	private static String textDeep(Map<?, ?> m, String... keys) {
		for (String k : keys) {
			Object v = m.get(k);
			if (v instanceof Map) {
				Map<?, ?> inner = (Map<?, ?>) v;
				for (String ik : new String[] { "name", "nsName", "value", "type", "$value", "string" }) {
					String s = scalar(inner.get(ik));
					if (s != null && !s.isEmpty()) {
						return s;
					}
				}
				continue;
			}
			String s = scalar(v);
			if (s != null && !s.isEmpty()) {
				return s;
			}
		}
		return "";
	}

	private static String scalar(Object o) {
		if (o == null || o instanceof Map || o instanceof List) {
			return null;
		}
		return o.toString().trim();
	}

	private static String emptyToNull(String s) {
		return s == null || s.isEmpty() ? null : s;
	}

	private static boolean flag(Object v, boolean dflt) {
		if (v == null) {
			return dflt;
		}
		if (v instanceof Boolean) {
			return (Boolean) v;
		}
		String s = v.toString().trim().toLowerCase(Locale.ROOT);
		if (s.equals("true") || s.equals("yes") || s.equals("enabled") || s.equals("1") || s.equals("on")) {
			return true;
		}
		if (s.equals("false") || s.equals("no") || s.equals("disabled") || s.equals("0") || s.equals("off")) {
			return false;
		}
		return dflt;
	}

	/** Epoch seconds/millis or ISO-8601 to epoch millis; null if unparsable. */
	static Long time(Object v) {
		if (v == null) {
			return null;
		}
		String s = v.toString().trim();
		if (s.isEmpty()) {
			return null;
		}
		try {
			long n = Long.parseLong(s);
			if (n <= 0) {
				return null;
			}
			return n < 100_000_000_000L ? n * 1000L : n;
		} catch (NumberFormatException ignore) {
			// fall through
		}
		try {
			return Instant.parse(s).toEpochMilli();
		} catch (DateTimeParseException ignore) {
			// fall through
		}
		try {
			return OffsetDateTime.parse(s).toInstant().toEpochMilli();
		} catch (DateTimeParseException ignore) {
			// fall through
		}
		try {
			return LocalDateTime.parse(s.replace(' ', 'T')).toInstant(ZoneOffset.UTC).toEpochMilli();
		} catch (DateTimeParseException ignore) {
			return null;
		}
	}
}
