package org.brlog.fuzzyfind.tests.connector;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import org.brlog.fuzzyfind.connector.ConnectorException;
import org.brlog.fuzzyfind.connector.ReadOnlyServiceAllowlist;
import org.junit.jupiter.api.Test;

class ReadOnlyServiceAllowlistTest {
	private static final Pattern WRITE_LIKE = Pattern.compile("(?i)(put|make|delete|lock|install|create|set|save|update|add|"
			+ "remove|reload|enable|disable|execute|restart|shutdown|import|write|rename|move|copy|publish|activate|"
			+ "suspend|resume|stop|start|run|invoke|clear|reset|apply)");

	@Test
	void containsExactlyTheReviewedReadOnlyNames() {
		Set<String> expected = new TreeSet<>(Arrays.asList("pub.scheduler:getUserTaskList",
				"wm.art.admin.connection:listAllResources", "wm.server.ns:getNode", "wm.server.ns:getNodeList",
				"wm.server.packages:packageInfo", "wm.server.packages:packageList", "wm.server.triggers:getTriggerReport"));
		assertEquals(expected, ReadOnlyServiceAllowlist.allowedServices());
	}

	@Test
	void writeServicesAreDenied() {
		List<String> denied = Arrays.asList("wm.server.ns:putNode", "wm.server.ns:makeNode", "wm.server.ns:deleteNode",
				"wm.server.ns:lockNode", "wm.server.ns:unLockNode", "wm.server.packages:packageDelete",
				"wm.server.packages:packageInstall", "wm.server.packages:packageEnable",
				"wm.server.packages:packageDisable", "wm.server.packages:packageReload", "pub.scheduler:addTask",
				"pub.scheduler:cancelTask", "wm.server.ns:*", "*", "", "wm.server.ns:getNodeList ",
				"WM.SERVER.NS:GETNODELIST", "wm.server.ns:getNodeList/../putNode", "wm.server.ns/getNodeList",
				"wm.server.ns:getNode*", "pub.flow:debugLog");
		for (String s : denied) {
			assertFalse(ReadOnlyServiceAllowlist.isAllowed(s), s);
			ConnectorException e = assertThrows(ConnectorException.class,
					() -> ReadOnlyServiceAllowlist.requireAllowed(s), s);
			assertEquals(ConnectorException.ErrorKind.UNSUPPORTED, e.kind());
		}
		assertFalse(ReadOnlyServiceAllowlist.isAllowed(null));
	}

	@Test
	void noAllowedNameLooksLikeAWriteVerb() {
		for (String s : ReadOnlyServiceAllowlist.allowedServices()) {
			String service = s.substring(s.indexOf(':') + 1);
			assertFalse(WRITE_LIKE.matcher(service).find(), "write-like verb in " + s);
			assertTrue(s.indexOf('*') < 0 && s.indexOf(':') > 0);
		}
	}

	@Test
	void allowedSetIsImmutable() {
		assertThrows(UnsupportedOperationException.class,
				() -> ReadOnlyServiceAllowlist.allowedServices().add("wm.server.ns:putNode"));
	}
}
