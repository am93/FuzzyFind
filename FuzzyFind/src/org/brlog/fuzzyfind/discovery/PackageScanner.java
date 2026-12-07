package org.brlog.fuzzyfind.discovery;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.brlog.fuzzyfind.connector.CancellationToken;
import org.brlog.fuzzyfind.connector.ConnectorException;
import org.brlog.fuzzyfind.connector.ConnectorException.ErrorKind;
import org.brlog.fuzzyfind.connector.CredentialScrubber;
import org.brlog.fuzzyfind.connector.IsConnector;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.ArtifactType;
import org.brlog.fuzzyfind.model.PackageInfo;
import org.brlog.fuzzyfind.model.ScanStatus;

/**
 * Reads one package: an iterative walk over the namespace tree (one {@code listChildren} call per folder) with a
 * depth limit, an artifact limit, a cycle/duplicate guard and a repeated-listing guard (a folder whose listing is
 * identical to that of one of its ancestors means the server ignored the folder parameter; it is skipped, not
 * descended into). A folder that cannot be read is skipped and recorded;
 * failing to read the package root fails the package. AUTH and TLS failures are rethrown because they affect the
 * whole scan.
 */
final class PackageScanner {
	private final IsConnector connector;
	private final DiscoveryOptions options;
	private final Enrichment enrichment;
	private final String profileId;

	PackageScanner(IsConnector connector, String profileId, DiscoveryOptions options, Enrichment enrichment) {
		this.connector = connector;
		this.profileId = profileId;
		this.options = options;
		this.enrichment = enrichment;
	}

	PackageOutcome scan(PackageInfo pkg, CancellationToken cancel) throws ConnectorException {
		return scan(pkg, cancel, options.maxArtifactsPerPackage());
	}

	/** @param artifactLimit artifacts this package may add (the per-package option, lowered by the per-scan budget) */
	PackageOutcome scan(PackageInfo pkg, CancellationToken cancel, int artifactLimit) throws ConnectorException {
		long t0 = System.nanoTime();
		Map<String, ArtifactRecord> records = new LinkedHashMap<>();
		List<String> skipped = new ArrayList<>();
		Set<String> seenFolders = new HashSet<>();
		Map<String, String> listingSignatures = new HashMap<>();
		Deque<String[]> stack = new ArrayDeque<>();
		stack.push(new String[] { "", "0" });
		seenFolders.add("");
		int nodeFailures = 0;
		boolean limitHit = false;
		String firstProblem = "";

		while (!stack.isEmpty()) {
			if (cancel.isCancelled()) {
				return outcome(pkg, ScanStatus.CANCELLED, records, skipped, "cancelled", t0, null);
			}
			String[] item = stack.pop();
			String ns = item[0];
			int depth = Integer.parseInt(item[1]);
			if (depth > options.maxDepth()) {
				skipped.add(ns);
				limitHit = true;
				firstProblem = firstProblem.isEmpty() ? "depth limit " + options.maxDepth() + " reached" : firstProblem;
				continue;
			}
			List<ArtifactRecord> children;
			try {
				children = connector.listChildren(pkg.name(), ns, cancel);
			} catch (ConnectorException e) {
				if (cancel.isCancelled()) {
					return outcome(pkg, ScanStatus.CANCELLED, records, skipped, "cancelled", t0, null);
				}
				if (e.kind() == ErrorKind.AUTH || e.kind() == ErrorKind.TLS) {
					throw e;
				}
				String msg = e.kind() + ": " + e.getMessage();
				if (ns.isEmpty()) {
					return outcome(pkg, ScanStatus.FAILED, new LinkedHashMap<>(), skipped, msg, t0, e.kind());
				}
				nodeFailures++;
				skipped.add(ns);
				firstProblem = firstProblem.isEmpty() ? "folder '" + ns + "': " + msg : firstProblem;
				if (nodeFailures >= options.maxNodeFailuresPerPackage()) {
					return outcome(pkg, ScanStatus.FAILED, new LinkedHashMap<>(), skipped,
							"too many unreadable folders; first: " + firstProblem, t0, e.kind());
				}
				continue;
			}
			String signature = signature(children);
			if (signature != null && !ns.isEmpty() && repeatsAncestor(ns, signature, listingSignatures)) {
				// the server ignored the namespace parameter and answered with an ancestor's listing again; taking it
				// over would invent nested folders that do not exist
				skipped.add(ns);
				firstProblem = firstProblem.isEmpty() ? "folder '" + ns
						+ "': listing identical to its parent's (server ignores the folder parameter?)" : firstProblem;
				continue;
			}
			if (signature != null) {
				listingSignatures.put(ns, signature);
			}
			for (ArtifactRecord r : children) {
				if (!r.id().packageName().equals(pkg.name())) {
					continue;
				}
				String qn = r.id().qualifiedName();
				if (r.type().equals(ArtifactType.FOLDER)) {
					if (!seenFolders.add(qn)) {
						continue; // cycle or duplicate folder
					}
					records.put(qn, r);
					stack.push(new String[] { qn, Integer.toString(depth + 1) });
				} else {
					records.put(qn, enrichment.apply(r));
				}
				if (records.size() >= artifactLimit) {
					limitHit = true;
					firstProblem = firstProblem.isEmpty() ? "artifact limit " + artifactLimit + " reached"
							: firstProblem;
					break;
				}
			}
			if (limitHit && records.size() >= artifactLimit) {
				for (String[] rest : stack) {
					skipped.add(rest[0]);
				}
				// the folder being listed may be incomplete too
				skipped.add(ns);
				break;
			}
		}
		if (skipped.isEmpty() && !limitHit) {
			for (ArtifactRecord s : enrichment.scheduleRecordsFor(profileId, pkg.name(),
					new ArrayList<>(records.values()))) {
				records.put(s.id().qualifiedName(), s);
			}
			return outcome(pkg, ScanStatus.SUCCESS, records, skipped, "", t0, null);
		}
		for (ArtifactRecord s : enrichment.scheduleRecordsFor(profileId, pkg.name(),
				new ArrayList<>(records.values()))) {
			records.put(s.id().qualifiedName(), s);
		}
		return outcome(pkg, ScanStatus.PARTIAL, records, skipped,
				skipped.size() + " folder(s) not read; first problem: " + firstProblem, t0, null);
	}

	/** Order independent fingerprint of a listing (kind + short name); null for listings too small to compare. */
	private static String signature(List<ArtifactRecord> children) {
		if (children.size() < 2) {
			return null;
		}
		List<String> parts = new ArrayList<>(children.size());
		for (ArtifactRecord r : children) {
			parts.add((r.type().equals(ArtifactType.FOLDER) ? "F" : "L") + r.name());
		}
		java.util.Collections.sort(parts);
		return String.join("\u0001", parts);
	}

	/** True if {@code signature} equals the listing of the package root or of any ancestor folder of {@code ns}. */
	private static boolean repeatsAncestor(String ns, String signature, Map<String, String> signatures) {
		String p = ns;
		while (true) {
			int dot = p.lastIndexOf('.');
			p = dot >= 0 ? p.substring(0, dot) : "";
			if (signature.equals(signatures.get(p))) {
				return true;
			}
			if (p.isEmpty()) {
				return false;
			}
		}
	}

	private PackageOutcome outcome(PackageInfo pkg, ScanStatus status, Map<String, ArtifactRecord> records,
			List<String> skipped, String message, long t0, ErrorKind kind) {
		long ms = (System.nanoTime() - t0) / 1_000_000L;
		return new PackageOutcome(pkg, status, new ArrayList<>(records.values()), skipped,
				CredentialScrubber.scrub(message), ms, kind);
	}
}
