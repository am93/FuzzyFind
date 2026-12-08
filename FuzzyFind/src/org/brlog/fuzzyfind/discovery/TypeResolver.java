package org.brlog.fuzzyfind.discovery;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.brlog.fuzzyfind.connector.CancellationToken;
import org.brlog.fuzzyfind.connector.ConnectorException;
import org.brlog.fuzzyfind.connector.ConnectorException.ErrorKind;
import org.brlog.fuzzyfind.connector.CredentialScrubber;
import org.brlog.fuzzyfind.connector.IsConnector;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.ArtifactType;

/**
 * Classifies items for which the node listing reported NO type value at all ("Unclassified") by looking each one up
 * with the read-only {@code wm.server.ns:getNode} and mapping the answer with the usual node type mapping. Nothing is
 * ever guessed from names: an item whose lookup fails or carries no type stays Unclassified and is counted.
 *
 * <p>Bounded and gentle: sequential, cancellable, at most {@code maxRequests} lookups per scan, results of the
 * previous index are reused (no request), and after {@link #MAX_CONSECUTIVE_FAILURES} failures in a row the scan stops
 * asking (the service is probably unavailable or forbidden). One instance per scan.
 */
final class TypeResolver {
	static final int MAX_CONSECUTIVE_FAILURES = 10;

	private final IsConnector connector;
	private final int maxRequests;
	private int requests;
	private int consecutiveFailures;
	private boolean stopped;
	private boolean capHit;
	private int unresolved;
	private int resolved;
	private int reused;
	private String firstFailure = "";

	TypeResolver(IsConnector connector, int maxRequests) {
		this.connector = connector;
		this.maxRequests = maxRequests;
	}

	/** True for an item the listing gave no type information for. */
	static boolean needsType(ArtifactRecord r) {
		if (!ArtifactType.UNKNOWN.equals(r.type())) {
			return false;
		}
		Map<String, String> x = r.extra();
		return !x.containsKey("rawType") && !x.containsKey("rawSubType") && !x.containsKey("svcSubType")
				&& !x.containsKey("nodeSubType");
	}

	/** Returns the outcome with the types filled in (the same instance when nothing was a candidate). */
	PackageOutcome resolve(PackageOutcome o, CancellationToken cancel, DiscoveryListener listener)
			throws ConnectorException {
		List<Integer> idx = new ArrayList<>();
		for (int i = 0; i < o.records().size(); i++) {
			if (needsType(o.records().get(i))) {
				idx.add(i);
			}
		}
		if (idx.isEmpty()) {
			return o;
		}
		List<ArtifactRecord> out = new ArrayList<>(o.records());
		String pkg = o.info().name();
		int done = 0;
		for (int i : idx) {
			if (cancel.isCancelled()) {
				break;
			}
			ArtifactRecord r = out.get(i);
			Optional<ArtifactRecord> prev = listener.previousRecord(pkg, r.id().qualifiedName());
			if (prev.isPresent() && !ArtifactType.UNKNOWN.equals(prev.get().type())) {
				out.set(i, apply(r, prev.get()));
				reused++;
			} else if (stopped || requests >= maxRequests) {
				capHit |= requests >= maxRequests;
				unresolved++;
			} else {
				requests++;
				try {
					Optional<ArtifactRecord> n = connector.getNodeMetadata(pkg, r.id().qualifiedName(), cancel);
					if (n.isPresent() && !ArtifactType.UNKNOWN.equals(n.get().type())) {
						out.set(i, apply(r, n.get()));
						resolved++;
					} else {
						unresolved++;
					}
					consecutiveFailures = 0;
				} catch (ConnectorException e) {
					if (cancel.isCancelled()) {
						break;
					}
					if (e.kind() == ErrorKind.AUTH || e.kind() == ErrorKind.TLS) {
						throw e;
					}
					unresolved++;
					if (firstFailure.isEmpty()) {
						firstFailure = CredentialScrubber.scrub(e.kind() + ": " + e.getMessage());
					}
					if (++consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
						stopped = true;
					}
				}
			}
			done++;
			listener.typesResolving(o.info(), done, idx.size());
		}
		return new PackageOutcome(o.info(), o.status(), out, o.skippedNamespaces(), o.message(), o.durationMillis(),
				o.errorKind());
	}

	private static ArtifactRecord apply(ArtifactRecord r, ArtifactRecord typed) {
		ArtifactRecord.Builder b = r.toBuilder().type(typed.type());
		for (String k : new String[] { "rawType", "rawSubType", "svcSubType", "nodeSubType" }) {
			String v = typed.extra().get(k);
			if (v != null) {
				b.extra(k, v);
			}
		}
		b.extra("typeSource", "getNode"); //$NON-NLS-1$ //$NON-NLS-2$
		if (r.description().isEmpty() && !typed.description().isEmpty()) {
			b.description(typed.description());
		}
		return b.build();
	}

	/** Lines for the scan report (empty when nothing noteworthy happened). */
	List<String> notes() {
		List<String> l = new ArrayList<>();
		if (unresolved > 0) {
			StringBuilder sb = new StringBuilder().append(unresolved).append(unresolved == 1 ? " item" : " items") //$NON-NLS-1$ //$NON-NLS-2$
					.append(" could not be classified (no type information from the listing or from getNode)"); //$NON-NLS-1$
			if (!firstFailure.isEmpty()) {
				sb.append("; first getNode failure: ").append(firstFailure); //$NON-NLS-1$
			}
			l.add(sb.toString());
		}
		if (capHit) {
			l.add("Type resolution stopped after " + maxRequests + " getNode requests (limit in the preferences); the remaining untyped items stay Unclassified."); //$NON-NLS-1$ //$NON-NLS-2$
		}
		if (stopped) {
			l.add("Type resolution stopped after " + MAX_CONSECUTIVE_FAILURES //$NON-NLS-1$
					+ " failed getNode requests in a row; the service may be unavailable or forbidden."); //$NON-NLS-1$
		}
		return l;
	}
}
