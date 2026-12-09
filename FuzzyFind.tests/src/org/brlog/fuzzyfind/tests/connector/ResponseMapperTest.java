package org.brlog.fuzzyfind.tests.connector;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.brlog.fuzzyfind.connector.ConnectorException;
import org.brlog.fuzzyfind.connector.MiniJson;
import org.brlog.fuzzyfind.connector.ResponseMapper;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.ArtifactType;
import org.brlog.fuzzyfind.model.PackageInfo;
import org.junit.jupiter.api.Test;

/** Tests of the tolerant parser against INVENTED shapes (see ResponseMapper's assumption list). */
class ResponseMapperTest {
	private static Object j(String s) {
		return MiniJson.parse(s);
	}

	@Test
	void packagesFromStringArrayAndObjectShapes() throws Exception {
		List<PackageInfo> a = ResponseMapper.packages(j("[\"A\",\"B\"]"));
		assertEquals(2, a.size());
		List<PackageInfo> b = ResponseMapper.packages(j("{\"packageList\":[{\"packageName\":\"X\",\"enabled\":false}]}"));
		assertEquals("X", b.get(0).name());
		assertEquals(false, b.get(0).enabled());
		assertTrue(ResponseMapper.packages(j("{}")).isEmpty());
		assertTrue(ResponseMapper.packages(j("[]")).isEmpty());
	}

	@Test
	void validJsonOfUnknownShapeIsAProtocolErrorNotAnEmptyList() {
		String[] bodies = { "{\"unrelated\":1}", "{\"message\":\"Please log in\",\"redirect\":\"/login\"}",
				"{\"status\":\"ok\"}", "\"OK\"", "42", "true" };
		for (String b : bodies) {
			assertEquals(ConnectorException.ErrorKind.PROTOCOL,
					assertThrows(ConnectorException.class, () -> ResponseMapper.nodes(j(b), "p", "P", "x"), b).kind(), b);
			assertEquals(ConnectorException.ErrorKind.PROTOCOL,
					assertThrows(ConnectorException.class, () -> ResponseMapper.packages(j(b)), b).kind(), b);
		}
		// genuinely empty answers stay empty
		assertTrue(assertDoesNotThrowNodes("{\"nodeList\":[]}").isEmpty());
		assertTrue(assertDoesNotThrowNodes("{}").isEmpty());
		assertTrue(assertDoesNotThrowNodes("[]").isEmpty());
	}

	private static List<ArtifactRecord> assertDoesNotThrowNodes(String json) {
		try {
			return ResponseMapper.nodes(j(json), "p", "P", "x");
		} catch (ConnectorException e) {
			throw new AssertionError(json, e);
		}
	}

	@Test
	void timeAcceptsSecondsMillisAndIso() throws Exception {
		List<PackageInfo> l = ResponseMapper.packages(j("[{\"name\":\"S\",\"lastModified\":1700000000},"
				+ "{\"name\":\"M\",\"lastModified\":1700000000000},{\"name\":\"I\",\"modified\":\"2024-01-02 03:04:05\"},"
				+ "{\"name\":\"N\",\"lastModified\":\"garbage\"}]"));
		assertEquals(1700000000000L, l.get(0).lastModified().longValue());
		assertEquals(1700000000000L, l.get(1).lastModified().longValue());
		assertTrue(l.get(2).lastModified() > 0);
		assertEquals(null, l.get(3).lastModified());
	}

	@Test
	void typeMappingTable() {
		assertEquals(ArtifactType.FOLDER, ResponseMapper.mapType("interface", null));
		assertEquals(ArtifactType.FOLDER, ResponseMapper.mapType("Folder", null));
		assertEquals(ArtifactType.SERVICE_FLOW, ResponseMapper.mapType("service", "flow"));
		assertEquals(ArtifactType.SERVICE_JAVA, ResponseMapper.mapType("service", "java"));
		assertEquals(ArtifactType.SERVICE_ADAPTER, ResponseMapper.mapType("service", "adapterService"));
		assertEquals(ArtifactType.SERVICE_ADAPTER, ResponseMapper.mapType("adapterService", null));
		assertEquals(ArtifactType.SERVICE_OTHER, ResponseMapper.mapType("service", null));
		assertEquals(ArtifactType.WS_DESCRIPTOR, ResponseMapper.mapType("webService", null));
		assertEquals(ArtifactType.DOCUMENT_TYPE, ResponseMapper.mapType("record", null));
		assertEquals(ArtifactType.SPECIFICATION, ResponseMapper.mapType("specification", null));
		assertEquals(ArtifactType.TRIGGER, ResponseMapper.mapType("trigger", null));
		assertEquals(ArtifactType.TRIGGER, ResponseMapper.mapType("jmsTrigger", null));
		assertEquals(ArtifactType.ADAPTER_CONNECTION, ResponseMapper.mapType("adapterConnection", null));
		assertEquals(ArtifactType.ADAPTER_NOTIFICATION, ResponseMapper.mapType("adapterNotification", null));
		assertEquals(ArtifactType.SCHEMA_XML, ResponseMapper.mapType("xmlSchema", null));
		assertEquals(ArtifactType.SCHEMA_FLATFILE, ResponseMapper.mapType("flatFileSchema", null));
		assertEquals(ArtifactType.SCHEMA_JSON, ResponseMapper.mapType("jsonSchema", null));
		assertEquals(ArtifactType.UNKNOWN, ResponseMapper.mapType("???", null)); // no usable value at all
		assertEquals(ArtifactType.UNKNOWN, ResponseMapper.mapType(null, null));
	}

	@Test
	void nodesFromStringsAndSplitKeysAndMaps() throws Exception {
		List<ArtifactRecord> a = ResponseMapper.nodes(j("{\"nodes\":[\"x:one\",\"two\"]}"), "p", "P", "x");
		assertEquals("x:one", a.get(0).id().qualifiedName());
		assertEquals("x:two", a.get(1).id().qualifiedName());
		assertEquals(ArtifactType.UNKNOWN, a.get(1).type());

		List<ArtifactRecord> b = ResponseMapper.nodes(j("{\"ifc\":[\"sub\"],\"services\":[{\"name\":\"s1\"}]}"), "p", "P", "x");
		assertEquals(ArtifactType.FOLDER, b.get(0).type());
		assertEquals("x.sub", b.get(0).id().qualifiedName());
		assertEquals("x", b.get(0).parentFolder());
		assertEquals("x:s1", b.get(1).id().qualifiedName());
		assertEquals(ArtifactType.SERVICE_OTHER, b.get(1).type());

		List<ArtifactRecord> c = ResponseMapper.nodes(j("{\"nodeList\":{\"q:one\":{\"type\":\"record\"}}}"), "p", "P", "q");
		assertEquals(ArtifactType.DOCUMENT_TYPE, c.get(0).type());
		assertEquals("one", c.get(0).name());

		assertTrue(ResponseMapper.nodes(j("{\"nodeList\":null}"), "p", "P", "").isEmpty());
		assertTrue(ResponseMapper.nodes(j("{}"), "p", "P", "").isEmpty());
	}

	@Test
	void errorDocumentsAreClassified() {
		ConnectorException f = assertThrows(ConnectorException.class,
				() -> ResponseMapper.nodes(j("{\"$error\":\"ACL denied\"}"), "p", "P", ""));
		assertEquals(ConnectorException.ErrorKind.FORBIDDEN, f.kind());
		ConnectorException g = assertThrows(ConnectorException.class,
				() -> ResponseMapper.packages(j("{\"error\":\"kaput\"}")));
		assertEquals(ConnectorException.ErrorKind.PROTOCOL, g.kind());
	}

	@Test
	void miniJsonBasics() {
		Object o = j("{\"a\":[1,2.5,-3e2,true,false,null,\"\\u00e4\\n\\\"\"],\"b\":{}}");
		assertTrue(o.toString().contains("ä"));
		assertThrows(IllegalArgumentException.class, () -> j("{\"a\":}"));
		assertThrows(IllegalArgumentException.class, () -> j(""));
		assertThrows(IllegalArgumentException.class, () -> j("[1,]"));
		assertThrows(IllegalArgumentException.class, () -> j("\"unterminated"));
		assertThrows(IllegalArgumentException.class, () -> j("[01x]"));
		String deep = "[".repeat(200) + "]".repeat(200);
		assertThrows(IllegalArgumentException.class, () -> j(deep));
		assertEquals(Long.valueOf(7), j("7"));
		assertEquals(Double.valueOf(7.5), j(" 7.5 "));
	}

	@Test
	void foldersAreRecognisedInRuntimeAndDeclaredStyle() throws Exception {
		List<ArtifactRecord> r = ResponseMapper.nodes(j("{\"nodeList\":["
				+ "{\"node_nsName\":\"a.b\",\"node_type\":\"interface\"},"
				+ "{\"name\":\"c\",\"nodeType\":\"interface\",\"package\":\"P\"},"
				+ "{\"node_nsName\":\"a:svc\",\"node_type\":\"service\",\"svc_type\":\"flow\"},"
				+ "{\"name\":\"doc\",\"nodeType\":\"record\"},"
				+ "{\"name\":\"mystery\",\"nodeType\":\"futureThing\"}]}"), "p", "P", "a");
		assertEquals(ArtifactType.FOLDER, r.get(0).type());
		assertEquals("a.b", r.get(0).id().qualifiedName());
		assertEquals(ArtifactType.FOLDER, r.get(1).type());
		assertEquals("a.c", r.get(1).id().qualifiedName()); // short name joined to the listed folder
		assertEquals(ArtifactType.SERVICE_FLOW, r.get(2).type());
		assertEquals("a", r.get(2).namespace());
		assertEquals("a:doc", r.get(3).id().qualifiedName());
		assertTrue(r.get(4).type().isDynamic()); // never dropped, never a bare Unknown
		assertEquals("Future Thing", r.get(4).type().displayName());
		assertEquals("futureThing", r.get(4).extra().get("rawType"));
	}

	@Test
	void shortChildNameEqualToItsParentIsAChildNotItself() throws Exception {
		List<ArtifactRecord> r = ResponseMapper.nodes(j("{\"nodeList\":[{\"name\":\"d1\",\"nodeType\":\"interface\"}]}"),
				"p", "P", "d1");
		assertEquals("d1.d1", r.get(0).id().qualifiedName());
		// a prefix that is not followed by a dot is not the parent namespace
		r = ResponseMapper.nodes(j("{\"nodeList\":[{\"name\":\"pkgx\",\"nodeType\":\"interface\"}]}"), "p", "P", "pkg");
		assertEquals("pkg.pkgx", r.get(0).id().qualifiedName());
	}

	@Test
	void packageServicesAreReadFromTheFlatList() throws Exception {
		assertEquals(List.of("a.b:x", "c:y"), ResponseMapper.packageServices(j("{\"services\":[\"a.b:x\",\" c:y \"],\"version\":\"1\"}")));
		assertTrue(ResponseMapper.packageServices(j("{\"services\":[]}")).isEmpty());
		assertThrows(ConnectorException.class, () -> ResponseMapper.packageServices(j("{\"other\":1}")));
	}

	@Test
	void adapterConnectionAttributesDoNotStoreSensitiveValues() throws Exception {
		String json = "{\"connections\":[{\"name\":\"a.b:conn\",\"type\":\"JDBC\",\"password\":\"hunter2\","
				+ "\"user\":\"scott\",\"dbUser\":\"x\",\"connectionURL\":\"jdbc:x://h/db\",\"serverName\":\"h1\","
				+ "\"state\":\"enabled\",\"note\":\"see jdbc:oracle:thin:@db1:1521/X now\"}]}";
		java.util.Map<String, String> attrs = ResponseMapper.adapterConnections(j(json)).get("a.b:conn");
		assertEquals("JDBC", attrs.get("connection.type"));
		assertEquals("enabled", attrs.get("connection.state"));
		for (java.util.Map.Entry<String, String> e : attrs.entrySet()) {
			String all = e.getKey() + "=" + e.getValue();
			assertFalse(all.contains("hunter2") || all.contains("scott") || all.contains("jdbc:x") || all.contains("db1"),
					all);
		}
		assertFalse(attrs.containsKey("connection.password"));
		assertFalse(attrs.containsKey("connection.user"));
		assertFalse(attrs.containsKey("connection.dbUser"));
		assertFalse(attrs.containsKey("connection.connectionURL"));
		assertFalse(attrs.containsKey("connection.serverName"));
	}
}
