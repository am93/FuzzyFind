package org.brlog.fuzzyfind.tests.connector;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
		assertEquals(ArtifactType.SERVICE_OTHER, ResponseMapper.mapType("webService", null));
		assertEquals(ArtifactType.DOCUMENT_TYPE, ResponseMapper.mapType("record", null));
		assertEquals(ArtifactType.SPECIFICATION, ResponseMapper.mapType("specification", null));
		assertEquals(ArtifactType.TRIGGER, ResponseMapper.mapType("trigger", null));
		assertEquals(ArtifactType.TRIGGER, ResponseMapper.mapType("jmsTrigger", null));
		assertEquals(ArtifactType.ADAPTER_CONNECTION, ResponseMapper.mapType("adapterConnection", null));
		assertEquals(ArtifactType.ADAPTER_NOTIFICATION, ResponseMapper.mapType("adapterNotification", null));
		assertEquals(ArtifactType.SCHEMA_XML, ResponseMapper.mapType("xmlSchema", null));
		assertEquals(ArtifactType.SCHEMA_FLATFILE, ResponseMapper.mapType("flatFileSchema", null));
		assertEquals(ArtifactType.SCHEMA_JSON, ResponseMapper.mapType("jsonSchema", null));
		assertEquals(ArtifactType.UNKNOWN, ResponseMapper.mapType("???", null));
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
}
