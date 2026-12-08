package org.brlog.fuzzyfind.tests.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import org.brlog.fuzzyfind.connector.CancellationToken;
import org.brlog.fuzzyfind.connector.HttpInvokeConnectorFactory;
import org.brlog.fuzzyfind.discovery.ArtifactDiscoverer;
import org.brlog.fuzzyfind.discovery.DiscoveryOptions;
import org.brlog.fuzzyfind.index.FileIndexStore;
import org.brlog.fuzzyfind.index.IndexSnapshot;
import org.brlog.fuzzyfind.model.ArtifactId;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.ArtifactType;
import org.brlog.fuzzyfind.model.ScanReport;
import org.brlog.fuzzyfind.model.ScanStatus;
import org.brlog.fuzzyfind.model.ServerProfile;
import org.brlog.fuzzyfind.scan.ScanProgress;
import org.brlog.fuzzyfind.scan.ScanRunner;
import org.brlog.fuzzyfind.tests.support.MockIsServer;
import org.brlog.fuzzyfind.tests.support.MockIsServer.Response;
import org.brlog.fuzzyfind.ui.model.StatusTextComposer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Items the listing leaves untyped are classified with getNode; nothing is guessed from names. */
class TypeResolutionMockServerTest {
	private static final String PKG_LIST = "wm.server.packages:packageList";
	private static final String NODE_LIST = "wm.server.ns:getNodeList";

	@TempDir
	Path root;

	private MockIsServer server;
	private FileIndexStore store;
	private ScanRunner runner;
	private ServerProfile profile;

	@BeforeEach
	void start() throws Exception {
		server = MockIsServer.http();
		store = new FileIndexStore(root, "s1");
		profile = server.profile("s1");
		server.override(PKG_LIST, null, null, Response.ok(MockIsServer.packages("PkgA")));
		server.override(NODE_LIST, "PkgA", "", Response.ok(MockIsServer.nodeList(bare("docs:Order"), bare("docs:Sch"),
				bare("svc:Flow"), bare("svc:Broken"), bare("svc:NoType"),
				"{\"node_nsName\":\"svc:Typed\",\"node_type\":\"service\",\"svc_type\":\"flow\"}")));
		server.overrideNode("docs:Order", Response.ok("{\"node\":{\"node_nsName\":\"docs:Order\",\"node_type\":\"record\"}}"));
		server.overrideNode("docs:Sch", Response.ok("{\"node_type\":\"schema\",\"node_nsName\":\"docs:Sch\"}"));
		server.overrideNode("svc:Flow", Response.ok("{\"node\":{\"svc_type\":\"flow\",\"svc_subtype\":\"default\"}}"));
		server.overrideNode("svc:Broken", Response.status(500, "{}"));
		server.overrideNode("svc:NoType", Response.ok("{\"node\":{\"node_nsName\":\"svc:NoType\"}}"));
		runner = new ScanRunner(new HttpInvokeConnectorFactory(),
				new ArtifactDiscoverer(DiscoveryOptions.defaults().withEnrichment(false)));
	}

	@AfterEach
	void stop() {
		server.close();
	}

	private static String bare(String qn) {
		return "{\"node_nsName\":\"" + qn + "\"}";
	}

	private ScanReport scan(DiscoveryOptions o, CancellationToken c, List<ScanProgress> progress) {
		ScanRunner r = new ScanRunner(new HttpInvokeConnectorFactory(), new ArtifactDiscoverer(o));
		runner = r;
		return r.run(profile, p -> MockIsServer.PASSWORD.toCharArray(), store, c, progress::add);
	}

	private ScanReport scan(DiscoveryOptions o) {
		return scan(o, CancellationToken.NONE, new ArrayList<>());
	}

	private DiscoveryOptions opts() {
		return DiscoveryOptions.defaults().withEnrichment(false);
	}

	private List<String> nodeRequests() {
		return server.requestLog().stream().filter(l -> l.contains("wm.server.ns/getNode?")).toList();
	}

	private ArtifactType typeOf(String qn) throws Exception {
		try (IndexSnapshot s = store.openCurrent().get()) {
			return s.artifacts().get(new ArtifactId("s1", "PkgA", qn)).get().type();
		}
	}

	@Test
	void untypedItemsAreClassifiedFromGetNodeInRecordSchemaAndServiceStyles() throws Exception {
		ScanReport r = scan(opts());
		assertEquals(ScanStatus.SUCCESS, r.status(), r.errors().toString());
		assertEquals(ArtifactType.DOCUMENT_TYPE, typeOf("docs:Order"));
		assertTrue(typeOf("docs:Sch").id().startsWith("schema"), typeOf("docs:Sch").id());
		assertEquals(ArtifactType.SERVICE_FLOW, typeOf("svc:Flow"));
		assertEquals(ArtifactType.UNKNOWN, typeOf("svc:Broken")); // failure is not fatal; the item stays Unclassified
		assertEquals(ArtifactType.UNKNOWN, typeOf("svc:NoType"));
		assertEquals(ArtifactType.SERVICE_FLOW, typeOf("svc:Typed"));
		try (IndexSnapshot s = store.openCurrent().get()) {
			ArtifactRecord order = s.artifacts().get(new ArtifactId("s1", "PkgA", "docs:Order")).get();
			assertEquals("record", order.extra().get("rawType")); // raw values are kept for the details dialog
		}
		assertTrue(r.errors().stream().anyMatch(e -> e.startsWith("2 items could not be classified")), r.errors().toString());
	}

	@Test
	void itemsThatAlreadyHaveATypeCostNoRequest() throws Exception {
		scan(opts());
		assertEquals(5, nodeRequests().size(), nodeRequests().toString());
		assertTrue(nodeRequests().stream().noneMatch(l -> l.contains("Typed")), nodeRequests().toString());
	}

	@Test
	void resolutionCanBeSwitchedOffAndStaysOffTheWire() throws Exception {
		ScanReport r = scan(opts().withTypeResolution(false, 100));
		assertEquals(ScanStatus.SUCCESS, r.status());
		assertEquals(0, nodeRequests().size());
		assertEquals(ArtifactType.UNKNOWN, typeOf("docs:Order"));
		assertFalse(r.errors().stream().anyMatch(e -> e.contains("could not be classified")), r.errors().toString());
	}

	@Test
	void requestCapLeavesTheRestUnclassifiedAndSaysSo() throws Exception {
		ScanReport r = scan(opts().withTypeResolution(true, 2));
		assertEquals(2, nodeRequests().size(), nodeRequests().toString());
		assertEquals(ArtifactType.DOCUMENT_TYPE, typeOf("docs:Order"));
		assertEquals(ArtifactType.UNKNOWN, typeOf("svc:Flow"));
		assertTrue(r.errors().stream().anyMatch(e -> e.contains("stopped after 2 getNode requests")), r.errors().toString());
	}

	@Test
	void rescanReusesTypesOfThePreviousIndexAndOnlyAsksAgainForUnresolvedItems() throws Exception {
		scan(opts());
		server.clearLog();
		scan(opts());
		List<String> again = nodeRequests();
		assertEquals(2, again.size(), again.toString()); // only Broken and NoType
		assertTrue(again.stream().allMatch(l -> l.contains("Broken") || l.contains("NoType")), again.toString());
		assertEquals(ArtifactType.DOCUMENT_TYPE, typeOf("docs:Order"));
		assertEquals(ArtifactType.SERVICE_FLOW, typeOf("svc:Flow"));
	}

	@Test
	void cancellationStopsTheLookupsAndKeepsThePreviousIndex() throws Exception {
		AtomicBoolean cancel = new AtomicBoolean();
		CancellationToken token = () -> cancel.get() || !nodeRequests().isEmpty() && cancel.compareAndSet(false, true);
		ScanReport r = scan(opts(), token, new ArrayList<>());
		assertEquals(ScanStatus.CANCELLED, r.status());
		assertTrue(nodeRequests().size() <= 2, nodeRequests().toString());
		assertTrue(store.openCurrent().isEmpty());
	}

	@Test
	void manyFailuresInARowStopTheLookups() throws Exception {
		List<String> items = new ArrayList<>();
		for (int i = 0; i < 30; i++) {
			items.add(bare("f:S" + i));
		}
		server.override(NODE_LIST, "PkgA", "", Response.ok(MockIsServer.nodeList(items.toArray(new String[0]))));
		for (int i = 0; i < 30; i++) {
			server.overrideNode("f:S" + i, Response.status(404, "{}"));
		}
		ScanReport r = scan(opts());
		assertEquals(10, nodeRequests().size());
		assertTrue(r.errors().stream().anyMatch(e -> e.contains("30 items could not be classified")), r.errors().toString());
		assertTrue(r.errors().stream().anyMatch(e -> e.contains("failed getNode requests in a row")), r.errors().toString());
	}

	@Test
	void progressAndTraceDescribeTheResolution() throws Exception {
		List<ScanProgress> progress = new ArrayList<>();
		scan(opts(), CancellationToken.NONE, progress);
		assertTrue(progress.stream().anyMatch(p -> p.typesTotal() == 5 && p.typesDone() >= 1));
		ScanProgress p = progress.stream().filter(x -> x.typesTotal() > 0).findFirst().get();
		assertTrue(StatusTextComposer.progress(p).contains("Resolving types (1/5)"), StatusTextComposer.progress(p));
		String trace = runner.lastTrace("s1").get();
		assertTrue(trace.contains("GET wm.server.ns:getNode?name="), trace);
		assertTrue(trace.contains("types resolved with getNode"), trace);
		assertTrue(trace.contains("node_type=record"), trace);
		assertTrue(trace.contains("body:"), trace); // sample of the first getNode answer
	}
}
