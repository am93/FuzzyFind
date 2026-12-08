package org.brlog.fuzzyfind.model;

import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * THE one place that decides the {@link ArtifactType} of a namespace node from the raw values the Integration
 * Server reports: node type ({@code node_type} / {@code nodeType}), node sub type ({@code node_subtype}), service
 * type ({@code svc_type} / {@code svcType}) and service sub type ({@code svc_subtype} / {@code svcSubType}).
 * {@code wm.server.ns:getNodeList} returns only {@code nodeType}, {@code svcType} and {@code svcSubType}
 * (CONFIRMED from its signature in the WmRoot package); {@code getNode} uses the {@code node.ndf} spelling.
 *
 * <p>All comparisons ignore case and every non-alphanumeric character ({@code webMethods/trigger} equals
 * {@code WEBMETHODSTRIGGER}). Evidence levels: {@link Evidence#CONFIRMED} = value seen in IS generated
 * {@code node.ndf} files or in an IS service signature; {@link Evidence#PARTIAL} = third party / derived;
 * {@link Evidence#UNVERIFIED} = tolerance guess. See {@code docs/IS-API.md} for the sources.
 *
 * <p>Precedence (first match wins):
 * <ol>
 * <li>folder node types ({@code interface} ...);</li>
 * <li>an exact, specific node type (record, schema, webServiceDescriptor, restDescriptor, restResource,
 * ConnectionData, AdapterRuntimeNotification, AdapterRuntimeListener, webMethods/trigger, ...);</li>
 * <li>an empty node type or {@code service}: decided by service type + service sub type (a sub type naming an adapter
 * notification overrides the service type; {@code flow} + {@code webservice} is a web service connector);</li>
 * <li>keyword fragments of an unrecognised node type ({@code NSWebServiceDescriptor}, {@code Foo Connection}...);</li>
 * <li>a recognised service type next to an unrecognised node type;</li>
 * <li>otherwise a <em>dynamic</em> type whose display name is the humanised raw values
 * ({@code node_type=foo, svc_type=bar} gives {@code Foo (bar)}); {@link ArtifactType#UNKNOWN} only when the server
 * reported no type information at all.</li>
 * </ol>
 */
public final class NodeTypeMapping {

	public enum Evidence {
		CONFIRMED, PARTIAL, UNVERIFIED
	}

	/** Outcome of {@link #derive}: the type, how well the rule is evidenced and a short rule name. */
	public static final class Result {
		private final ArtifactType type;
		private final Evidence evidence;
		private final String rule;

		Result(ArtifactType type, Evidence evidence, String rule) {
			this.type = type;
			this.evidence = evidence;
			this.rule = rule;
		}

		public ArtifactType type() {
			return type;
		}

		public Evidence evidence() {
			return evidence;
		}

		public String rule() {
			return rule;
		}
	}

	private static final int MAX_RAW = 60;
	private static final Pattern WORD_SPLIT = Pattern
			.compile("[^\\p{L}\\p{N}]+|(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])");

	/** normalised node type -> result (exact rows). */
	private static final Map<String, Result> NODE_TYPES = new HashMap<>();

	private static void node(Evidence e, ArtifactType t, String... rawNames) {
		for (String n : rawNames) {
			NODE_TYPES.put(norm(n), new Result(t, e, "node_type=" + n));
		}
	}

	static {
		Evidence c = Evidence.CONFIRMED;
		Evidence p = Evidence.PARTIAL;
		Evidence u = Evidence.UNVERIFIED;
		node(c, ArtifactType.FOLDER, "interface");
		node(u, ArtifactType.FOLDER, "folder", "ifc", "directory", "package", "namespace", "ns", "NSInterface", "NSFolder");
		node(c, ArtifactType.DOCUMENT_TYPE, "record");
		node(u, ArtifactType.DOCUMENT_TYPE, "documentType", "doctype", "document", "IODocument", "NSRecord");
		node(c, ArtifactType.SCHEMA_XML, "schema");
		node(u, ArtifactType.SCHEMA_XML, "xmlSchema", "xsd", "NSSchema");
		node(u, ArtifactType.SCHEMA_FLATFILE, "flatFileSchema", "ffSchema", "flatFile");
		node(u, ArtifactType.SCHEMA_FLATFILE_DICTIONARY, "flatFileDictionary", "ffDictionary");
		node(u, ArtifactType.SCHEMA_JSON, "jsonSchema");
		node(c, ArtifactType.WS_DESCRIPTOR, "webServiceDescriptor");
		node(u, ArtifactType.WS_DESCRIPTOR, "wsd", "wsDescriptor", "webService");
		node(c, ArtifactType.REST_DESCRIPTOR, "restDescriptor");
		node(c, ArtifactType.REST_RESOURCE, "restResource");
		node(c, ArtifactType.ADAPTER_CONNECTION, "ConnectionData");
		node(u, ArtifactType.ADAPTER_CONNECTION, "adapterConnection", "connection", "artConnection");
		node(c, ArtifactType.ADAPTER_NOTIFICATION, "AdapterRuntimeNotification");
		node(u, ArtifactType.ADAPTER_NOTIFICATION, "adapterNotification", "notification", "pollingNotification",
				"listenerNotification");
		node(c, ArtifactType.ADAPTER_LISTENER, "AdapterRuntimeListener");
		node(u, ArtifactType.ADAPTER_LISTENER, "adapterListener", "listener");
		node(c, ArtifactType.TRIGGER, "webMethods/trigger");
		node(p, ArtifactType.TRIGGER, "trigger");
		node(u, ArtifactType.TRIGGER, "jmsTrigger", "brokerTrigger", "triggerJms", "triggerBroker", "mqttTrigger",
				"messagingTrigger");
		node(u, ArtifactType.SPECIFICATION, "specification", "spec", "serviceSpecification");
		node(p, ArtifactType.SERVICE_ADAPTER, "adapterService", "adapterSvc");
		node(u, ArtifactType.SERVICE_FLOW, "flow", "flowService");
		node(u, ArtifactType.SERVICE_JAVA, "java", "javaService");
		node(u, ArtifactType.SERVICE_XSLT, "xslt", "xsltService");
		node(p, ArtifactType.SCHEDULE, "schedule", "scheduledTask");
	}

	private NodeTypeMapping() {
	}

	/** Mapping rows (normalised node type to rule description) for documentation and tests. */
	public static Map<String, Result> nodeTypeRows() {
		return Collections.unmodifiableMap(NODE_TYPES);
	}

	/** Shortcut for {@code derive(...).type()}. */
	public static ArtifactType map(String nodeType, String nodeSubType, String svcType, String svcSubType) {
		return derive(nodeType, nodeSubType, svcType, svcSubType).type;
	}

	public static Result derive(String nodeType, String nodeSubType, String svcType, String svcSubType) {
		String nt = noInfo(norm(nodeType));
		String ns = noInfo(norm(nodeSubType));
		String st = noInfo(norm(svcType));
		String ss = noInfo(norm(svcSubType));
		if (nt.isEmpty() && ns.isEmpty() && st.isEmpty() && ss.isEmpty()) {
			return new Result(ArtifactType.UNKNOWN, Evidence.CONFIRMED, "no type information");
		}
		// 1 + 2: exact node types
		Result exact = NODE_TYPES.get(nt);
		if (exact != null) {
			ArtifactType refined = refineExact(exact.type, ns, ss);
			return refined == exact.type ? exact : new Result(refined, Evidence.UNVERIFIED, exact.rule + " + sub type");
		}
		// 3: services (node.ndf leaves node_type out for services; getNodeList may report "service" or nothing)
		if (nt.isEmpty() || nt.equals("service") || nt.equals("nsservice") || nt.equals("svc")) {
			Result r = byService(st, ss, ns);
			if (r != null) {
				return r;
			}
			if (st.isEmpty() && ss.isEmpty() && nt.length() > 0) {
				return new Result(ArtifactType.SERVICE_OTHER, Evidence.PARTIAL, "node_type=service without svc_type");
			}
			return dynamic(nodeType, nodeSubType, svcType, svcSubType, "unrecognised service type");
		}
		// 4: keyword fragments of an unrecognised node type
		ArtifactType frag = byFragment(nt);
		if (frag != null) {
			return new Result(frag, Evidence.UNVERIFIED, "node_type contains keyword");
		}
		// 5: a recognised service type next to an unrecognised node type
		Result bySvc = byService(st, ss, ns);
		if (bySvc != null) {
			return new Result(bySvc.type, Evidence.UNVERIFIED, bySvc.rule + " (node_type not recognised)");
		}
		return dynamic(nodeType, nodeSubType, svcType, svcSubType, "unrecognised node type");
	}

	/** "unknown" / "default" are placeholders the server writes when it has no value. */
	private static String noInfo(String n) {
		return n.equals("unknown") || n.equals("default") ? "" : n;
	}

	private static ArtifactType refineExact(ArtifactType base, String ns, String ss) {
		if (base.equals(ArtifactType.SCHEMA_XML)) {
			if (ns.contains("flatfile")) {
				return ArtifactType.SCHEMA_FLATFILE;
			}
			if (ns.contains("json")) {
				return ArtifactType.SCHEMA_JSON;
			}
		}
		return base;
	}

	/** Service type decision; null when {@code svcType} / {@code svcSubType} name nothing known. */
	private static Result byService(String st, String ss, String ns) {
		// a sub type naming an adapter notification / listener overrides the service type
		for (String x : new String[] { ss, ns }) {
			if (x.contains("adapternotification") || x.contains("pollingnotification")
					|| x.contains("listenernotification") || x.equals("notification")) {
				return new Result(ArtifactType.ADAPTER_NOTIFICATION, Evidence.UNVERIFIED, "svc_subtype=" + x);
			}
			if (x.contains("adapterlistener")) {
				return new Result(ArtifactType.ADAPTER_LISTENER, Evidence.UNVERIFIED, "svc_subtype=" + x);
			}
		}
		if (st.equals("flow") || st.equals("flowservice")) {
			if (ss.equals("webservice") || ss.equals("webserviceconnector") || ss.equals("wsconnector")) {
				return new Result(ArtifactType.SERVICE_WS_CONNECTOR, Evidence.PARTIAL, "svc_type=flow, svc_subtype=webservice");
			}
			return new Result(ArtifactType.SERVICE_FLOW, Evidence.CONFIRMED, "svc_type=flow");
		}
		if (st.equals("java") || st.equals("javaservice")) {
			return new Result(ArtifactType.SERVICE_JAVA, Evidence.CONFIRMED, "svc_type=java");
		}
		if (st.equals("adapterservice") || st.equals("adaptersvc") || st.equals("adapter") || st.equals("art")) {
			return new Result(ArtifactType.SERVICE_ADAPTER, Evidence.CONFIRMED, "svc_type=AdapterService");
		}
		if (st.equals("spec") || st.equals("specification")) {
			return new Result(ArtifactType.SPECIFICATION, Evidence.CONFIRMED, "svc_type=spec");
		}
		if (st.equals("xsltservice") || st.equals("xslt")) {
			return new Result(ArtifactType.SERVICE_XSLT, Evidence.CONFIRMED, "svc_type=xsltservice");
		}
		if (st.equals("cloudservice")) {
			return new Result(ArtifactType.SERVICE_CLOUD, Evidence.PARTIAL, "svc_type=CloudService");
		}
		if (st.equals("c") || st.equals("cservice") || st.equals("service")) {
			return new Result(ArtifactType.SERVICE_OTHER, Evidence.UNVERIFIED, "svc_type=" + st);
		}
		return null;
	}

	private static ArtifactType byFragment(String t) {
		if (t.contains("interface") || t.contains("folder")) {
			return ArtifactType.FOLDER;
		}
		if (t.contains("webservicedescriptor")) {
			return ArtifactType.WS_DESCRIPTOR;
		}
		if (t.contains("restdescriptor")) {
			return ArtifactType.REST_DESCRIPTOR;
		}
		if (t.contains("restresource")) {
			return ArtifactType.REST_RESOURCE;
		}
		if (t.contains("connection")) {
			return ArtifactType.ADAPTER_CONNECTION;
		}
		if (t.contains("listener")) {
			return ArtifactType.ADAPTER_LISTENER;
		}
		if (t.contains("notification")) {
			return ArtifactType.ADAPTER_NOTIFICATION;
		}
		if (t.contains("trigger")) {
			return ArtifactType.TRIGGER;
		}
		if (t.contains("flatfiledictionary")) {
			return ArtifactType.SCHEMA_FLATFILE_DICTIONARY;
		}
		if (t.contains("flatfile")) {
			return ArtifactType.SCHEMA_FLATFILE;
		}
		if (t.contains("jsonschema")) {
			return ArtifactType.SCHEMA_JSON;
		}
		if (t.contains("schema")) {
			return ArtifactType.SCHEMA_XML;
		}
		if (t.contains("specification")) {
			return ArtifactType.SPECIFICATION;
		}
		if (t.contains("record") || t.contains("doctype") || t.contains("documenttype")) {
			return ArtifactType.DOCUMENT_TYPE;
		}
		if (t.contains("adapterservice")) {
			return ArtifactType.SERVICE_ADAPTER;
		}
		if (t.contains("flowservice")) {
			return ArtifactType.SERVICE_FLOW;
		}
		if (t.contains("javaservice")) {
			return ArtifactType.SERVICE_JAVA;
		}
		return null;
	}

	// ---------------------------------------------------------------- dynamic types

	private static Result dynamic(String nodeType, String nodeSubType, String svcType, String svcSubType, String why) {
		return new Result(dynamicType(nodeType, nodeSubType, svcType, svcSubType), Evidence.UNVERIFIED,
				"dynamic: " + why);
	}

	/**
	 * Type for raw values that are not in the table. Its id {@code other:nt|st|ss|ns} carries the (bounded, escaped)
	 * raw values, so the display name is rebuilt by {@link ArtifactType#of(String)} after a restart.
	 */
	public static ArtifactType dynamicType(String nodeType, String nodeSubType, String svcType, String svcSubType) {
		String[] raw = { clip(nodeType), clip(svcType), clip(svcSubType), clip(nodeSubType) };
		StringBuilder id = new StringBuilder(ArtifactType.DYNAMIC_PREFIX);
		for (int i = 0; i < raw.length; i++) {
			if (i > 0) {
				id.append('|');
			}
			id.append(escape(raw[i]));
		}
		return ArtifactType.unregistered(id.toString(), displayOf(raw));
	}

	/** Decodes an id produced by {@link #dynamicType}; never fails (malformed ids give a plain placeholder). */
	static ArtifactType dynamicFromId(String id) {
		String body = id.substring(ArtifactType.DYNAMIC_PREFIX.length());
		String[] parts = body.split("\\|", -1);
		String[] raw = new String[4];
		for (int i = 0; i < 4; i++) {
			raw[i] = i < parts.length ? unescape(parts[i]) : "";
		}
		return ArtifactType.unregistered(id, displayOf(raw));
	}

	/** @param raw node type, service type, service sub type, node sub type */
	private static String displayOf(String[] raw) {
		String head = null;
		int headIdx = -1;
		for (int i = 0; i < raw.length; i++) {
			if (!noInfo(norm(raw[i])).isEmpty()) {
				head = raw[i];
				headIdx = i;
				break;
			}
		}
		if (head == null) {
			return ArtifactType.UNKNOWN.displayName();
		}
		StringBuilder details = new StringBuilder();
		for (int i = headIdx + 1; i < raw.length; i++) {
			String v = raw[i];
			String n = norm(v);
			if (v.isEmpty() || n.equals("unknown") || n.equals("default") || n.equals(norm(head))) {
				continue;
			}
			if (details.length() > 0) {
				details.append('/');
			}
			details.append(v);
		}
		String name = humanise(head);
		return details.length() == 0 ? name : name + " (" + details + ")";
	}

	/** {@code adapterFoo_bar} gives {@code Adapter Foo Bar}; {@code foo} gives {@code Foo}. */
	static String humanise(String s) {
		StringBuilder sb = new StringBuilder();
		for (String w : WORD_SPLIT.split(s.trim())) {
			if (w.isEmpty()) {
				continue;
			}
			if (sb.length() > 0) {
				sb.append(' ');
			}
			sb.append(Character.toUpperCase(w.charAt(0))).append(w, 1, w.length());
		}
		return sb.length() == 0 ? s.trim() : sb.toString();
	}

	private static String clip(String s) {
		if (s == null) {
			return "";
		}
		String t = s.trim().replace('\r', ' ').replace('\n', ' ');
		return t.length() > MAX_RAW ? t.substring(0, MAX_RAW) : t;
	}

	private static String escape(String s) {
		return s.replace("%", "%25").replace("|", "%7C");
	}

	private static String unescape(String s) {
		return s.replace("%7C", "|").replace("%25", "%");
	}

	/** Lower case letters and digits only. */
	public static String norm(String s) {
		if (s == null) {
			return "";
		}
		StringBuilder sb = new StringBuilder(s.length());
		for (int i = 0; i < s.length(); i++) {
			char c = Character.toLowerCase(s.charAt(i));
			if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) {
				sb.append(c);
			}
		}
		return sb.toString().toLowerCase(Locale.ROOT);
	}
}
