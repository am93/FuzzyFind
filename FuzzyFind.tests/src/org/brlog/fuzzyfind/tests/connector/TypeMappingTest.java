package org.brlog.fuzzyfind.tests.connector;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.brlog.fuzzyfind.connector.MiniJson;
import org.brlog.fuzzyfind.connector.ResponseMapper;
import org.brlog.fuzzyfind.connector.ScanTrace;
import org.brlog.fuzzyfind.connector.TypeSurvey;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.ArtifactType;
import org.brlog.fuzzyfind.model.NodeTypeMapping;
import org.junit.jupiter.api.Test;

/** Combination mapping of node type / service type / sub types, in both key styles. */
class TypeMappingTest {
	private static Object j(String s) {
		return MiniJson.parse(s);
	}

	private static ArtifactType one(String itemJson) throws Exception {
		List<ArtifactRecord> l = ResponseMapper.nodes(j("{\"nodeList\":[" + itemJson + "]}"), "p", "P", "a");
		assertEquals(1, l.size());
		return l.get(0).type();
	}

	/** Declared getNodeList style (camelCase) and node.ndf style (snake case) of the same node. */
	private static void both(ArtifactType expected, String nodeType, String svcType, String svcSubType) throws Exception {
		String camel = "{\"name\":\"a:x\"" + kv("nodeType", nodeType) + kv("svcType", svcType) + kv("svcSubType", svcSubType) + "}";
		String snake = "{\"node_nsName\":\"a:x\"" + kv("node_type", nodeType) + kv("svc_type", svcType)
				+ kv("svc_subtype", svcSubType) + "}";
		assertEquals(expected, one(camel), camel);
		assertEquals(expected, one(snake), snake);
	}

	private static String kv(String k, String v) {
		return v == null ? "" : ",\"" + k + "\":\"" + v + "\"";
	}

	@Test
	void everyMappedTypeInBothKeyStyles() throws Exception {
		both(ArtifactType.SERVICE_FLOW, "service", "flow", "default");
		both(ArtifactType.SERVICE_FLOW, null, "flow", "unknown"); // node.ndf omits node_type for services
		both(ArtifactType.SERVICE_FLOW, "", "flow", null);
		both(ArtifactType.SERVICE_JAVA, "service", "java", "unknown");
		both(ArtifactType.SERVICE_ADAPTER, "service", "AdapterService", "unknown");
		both(ArtifactType.SERVICE_WS_CONNECTOR, null, "flow", "webservice");
		both(ArtifactType.SERVICE_XSLT, null, "xsltservice", "unknown");
		both(ArtifactType.SERVICE_CLOUD, null, "CloudService", null);
		both(ArtifactType.SERVICE_OTHER, "service", null, null);
		both(ArtifactType.SPECIFICATION, null, "spec", "default");
		both(ArtifactType.DOCUMENT_TYPE, "record", null, null);
		both(ArtifactType.SCHEMA_XML, "schema", null, null);
		both(ArtifactType.WS_DESCRIPTOR, "webServiceDescriptor", null, null);
		both(ArtifactType.REST_DESCRIPTOR, "restDescriptor", null, null);
		both(ArtifactType.REST_RESOURCE, "restResource", null, null);
		both(ArtifactType.ADAPTER_CONNECTION, "ConnectionData", null, null);
		both(ArtifactType.ADAPTER_NOTIFICATION, "AdapterRuntimeNotification", null, null);
		both(ArtifactType.ADAPTER_LISTENER, "AdapterRuntimeListener", null, null);
		both(ArtifactType.TRIGGER, "webMethods/trigger", null, null);
		both(ArtifactType.TRIGGER, "trigger", null, null);
		both(ArtifactType.FOLDER, "interface", null, null);
	}

	@Test
	void keySpellingCaseAndObjectValuesAreTolerated() throws Exception {
		assertEquals(ArtifactType.SERVICE_JAVA, one("{\"name\":\"a:x\",\"NODE_TYPE\":\"service\",\"Svc_Type\":\"java\"}"));
		assertEquals(ArtifactType.SERVICE_FLOW,
				one("{\"name\":\"a:x\",\"nodeType\":{\"name\":\"service\"},\"svcType\":{\"value\":\"flow\"}}"));
		assertEquals(ArtifactType.ADAPTER_NOTIFICATION, one(
				"{\"name\":\"a:x\",\"node_type\":\"AdapterRuntimeNotification\",\"type\":\"record\"}")); // node_type beats plain type
		assertEquals(ArtifactType.DOCUMENT_TYPE, ResponseMapper.mapType("  RECORD ", null));
		assertEquals(ArtifactType.TRIGGER, ResponseMapper.mapType("WEBMETHODS_Trigger", null));
	}

	@Test
	void combinationPrecedence() throws Exception {
		// a sub type naming an adapter notification overrides the adapter service type
		assertEquals(ArtifactType.ADAPTER_NOTIFICATION, NodeTypeMapping.map("service", null, "adapter", "AdapterNotification"));
		assertEquals(ArtifactType.SERVICE_ADAPTER, NodeTypeMapping.map("service", null, "adapter", "unknown"));
		// a specific node type beats the service type
		assertEquals(ArtifactType.DOCUMENT_TYPE, NodeTypeMapping.map("record", null, "flow", "default"));
		// an unknown node type next to a known service type is decided by the service type
		assertEquals(ArtifactType.SERVICE_JAVA, NodeTypeMapping.map("customNode", null, "java", null));
		// node sub type refines schemas
		assertEquals(ArtifactType.SCHEMA_FLATFILE, NodeTypeMapping.map("schema", "flatFile", null, null));
		assertEquals(ArtifactType.SCHEMA_JSON, NodeTypeMapping.map("schema", "jsonSchema", null, null));
		// keyword fragments of decorated names
		assertEquals(ArtifactType.WS_DESCRIPTOR, NodeTypeMapping.map("NSWebServiceDescriptor", null, null, null));
		assertEquals(ArtifactType.SCHEMA_FLATFILE_DICTIONARY, NodeTypeMapping.map("Flat File Dictionary", null, null, null));
		assertEquals(ArtifactType.SCHEMA_FLATFILE, NodeTypeMapping.map("Flat File Schema", null, null, null));
	}

	@Test
	void evidenceLevelsAreExposed() {
		assertEquals(NodeTypeMapping.Evidence.CONFIRMED, NodeTypeMapping.derive("record", null, null, null).evidence());
		assertEquals(NodeTypeMapping.Evidence.PARTIAL, NodeTypeMapping.derive(null, null, "flow", "webservice").evidence());
		assertEquals(NodeTypeMapping.Evidence.UNVERIFIED, NodeTypeMapping.derive("xmlSchema", null, null, null).evidence());
	}

	@Test
	void unmappedCombinationsGetHumanisedDynamicTypesNeverUnknown() throws Exception {
		ArtifactType t = one("{\"name\":\"a:x\",\"node_type\":\"foo\",\"svc_type\":\"bar\"}");
		assertEquals("Foo (bar)", t.displayName());
		assertTrue(t.isDynamic());
		assertNotEquals(ArtifactType.UNKNOWN, t);
		assertEquals(ArtifactType.GENERIC_ICON_KEY, t.iconKey());
		assertEquals("Service (wmscript)", one("{\"name\":\"a:x\",\"nodeType\":\"service\",\"svcType\":\"wmscript\"}").displayName());
		assertEquals("Adapter Foo Bar", NodeTypeMapping.map("adapter_fooBar", null, null, null).displayName());
		assertEquals("Foo (bar/baz)", NodeTypeMapping.map("foo", null, "bar", "baz").displayName());
		// placeholders are not information: no type info at all is the only Unclassified case
		assertEquals(ArtifactType.UNKNOWN, NodeTypeMapping.map("unknown", "unknown", null, "default"));
		assertEquals("Unclassified", ArtifactType.UNKNOWN.displayName());
		// raw values stay available for the details dialog
		List<ArtifactRecord> l = ResponseMapper.nodes(j("{\"nodeList\":[{\"name\":\"a:x\",\"nodeType\":\"foo\",\"svcType\":\"bar\","
				+ "\"svcSubType\":\"baz\",\"node_subtype\":\"qux\"}]}"), "p", "P", "a");
		assertEquals("foo", l.get(0).extra().get("rawType"));
		assertEquals("bar", l.get(0).extra().get("rawSubType"));
		assertEquals("baz", l.get(0).extra().get("svcSubType"));
		assertEquals("qux", l.get(0).extra().get("nodeSubType"));
	}

	@Test
	void dynamicIdsRoundTripThroughArtifactTypeOf() {
		ArtifactType t = NodeTypeMapping.dynamicType("we|ird%x", null, "svc", null);
		assertTrue(t.id().startsWith("other:"));
		ArtifactType back = ArtifactType.of(t.id());
		assertEquals(t, back);
		assertEquals(t.displayName(), back.displayName());
		assertEquals("We Ird X (svc)", back.displayName());
		assertFalse(back.isRegistered());
		// bounded
		assertTrue(NodeTypeMapping.dynamicType("x".repeat(500), null, null, null).id().length() < 100);
	}

	@Test
	void surveyListsCombinationsAndKeySets() throws Exception {
		TypeSurvey s = new TypeSurvey();
		ResponseMapper.nodes(j("{\"nodeList\":[{\"name\":\"a:f1\",\"nodeType\":\"service\",\"svcType\":\"flow\",\"svcSubType\":\"default\"},"
				+ "{\"name\":\"a:f2\",\"nodeType\":\"service\",\"svcType\":\"flow\",\"svcSubType\":\"default\"},"
				+ "{\"name\":\"a:d\",\"nodeType\":\"record\"},{\"name\":\"sub\",\"nodeType\":\"interface\"}]}"), "p", "P", "a", s);
		String r = s.render();
		assertTrue(r.contains("(node_type=service, svc_type=flow, svc_subtype=default) -> Flow Service x2"), r);
		assertTrue(r.contains("(node_type=record, svc_type=-, svc_subtype=-) -> Document Type x1"), r);
		assertTrue(r.contains("item keys [name, nodeType, svcSubType, svcType] x2"), r);
		assertTrue(s.hasItems());
		ScanTrace t = new ScanTrace();
		ScanTrace.Entry e = t.record("wm.server.ns:getNodeList", java.util.Map.of("package", "P"), 200, 10, 1, null, "{}");
		t.typeSurvey(e, s);
		TypeSurvey empty = new TypeSurvey();
		t.typeSurvey(t.record("wm.server.ns:getNodeList", java.util.Map.of("package", "Q"), 200, 10, 1, null, "{}"), empty);
		assertTrue(t.render().contains("Flow Service x2"));
		assertEquals(1, t.render().split("type survey of this listing", -1).length - 1); // once per trace
	}
}
