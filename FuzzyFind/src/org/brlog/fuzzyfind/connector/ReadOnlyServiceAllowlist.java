package org.brlog.fuzzyfind.connector;

import java.util.Arrays;
import java.util.Collections;
import java.util.Set;
import java.util.TreeSet;

/**
 * Final, closed list of Integration Server services FuzzyFind may invoke. Every connector request MUST go through
 * {@link #requireAllowed(String)} before anything is sent; there is no way to extend the list at runtime or via
 * preferences. Only read-only (list/get/browse) services may ever be added here.
 *
 * <p>Entries are qualified as {@code folder.sub:service}. The set is a compile-time constant; there is no runtime or
 * preference based extension. The empty-list default of the skeleton has been replaced by the exact names below.
 */
public final class ReadOnlyServiceAllowlist {

	/**
	 * EXACT service names (no wildcards, no prefixes) of read-only list/get services. Keep sorted and immutable. The
	 * evidence for each name is documented in docs/IS-API.md; none of them is documented as side-effect free by the
	 * vendor, so they are verified read-style by name only. NEVER add a service that creates, changes, deletes, locks,
	 * installs or runs anything.
	 */
	private static final Set<String> ALLOWED = Collections.unmodifiableSet(new TreeSet<String>(Arrays.asList(
			"pub.scheduler:getUserTaskList",
			"wm.art.admin.connection:listAllResources",
			"wm.server.ns:getNode",
			"wm.server.ns:getNodeList",
			"wm.server.packages:packageInfo",
			"wm.server.packages:packageList",
			"wm.server.triggers:getTriggerReport")));

	private ReadOnlyServiceAllowlist() {
	}

	public static boolean isAllowed(String serviceName) {
		return serviceName != null && ALLOWED.contains(serviceName);
	}

	/**
	 * @throws ConnectorException with kind {@link ConnectorException.ErrorKind#UNSUPPORTED} if the service is not on
	 *                            the allowlist; nothing must be sent to the server in that case
	 */
	public static void requireAllowed(String serviceName) throws ConnectorException {
		if (!isAllowed(serviceName)) {
			throw new ConnectorException(ConnectorException.ErrorKind.UNSUPPORTED,
					"Service is not on the read-only allowlist: " + serviceName);
		}
	}

	/** Unmodifiable sorted view of all allowed service names. */
	public static Set<String> allowedServices() {
		return ALLOWED;
	}
}
