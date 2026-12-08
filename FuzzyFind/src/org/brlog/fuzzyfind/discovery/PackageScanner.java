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
import org.brlog.fuzzyfind.connector.NodeListing;
import org.brlog.fuzzyfind.model.ArtifactId;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.ArtifactType;
import org.brlog.fuzzyfind.model.PackageInfo;
import org.brlog.fuzzyfind.model.ScanStatus;

/**
 * Reads one package: an iterative walk over the namespace tree (one listing call per folder) down to the leaves, with
 * a depth limit, an artifact limit, a cycle/duplicate guard and a conservative repeated-listing guard. Folders are
 * used for traversal only: the outcome contains ITEMS (services, document types, ...) and no folder records.
 *
 * <p>Repeated-listing guard: only when the answer for a folder is identical (same body digest, or - for connectors
 * without digest - the same fully qualified entries) to that of the package root or one of its ancestors, the
 * listing has at least two entries and the requested folder differs, the listing is requested ONCE more with the
 * folder's short name as parameter; if that is still the ancestor's listing the folder is skipped and recorded
 * (the server then ignores the folder parameter). Siblings are never compared.
 *
 * <p>Fallback: when the walk finds no item at all, or the guard fired, the flat service list of the package
 * ({@code packageInfo}) is merged in and the package is reported PARTIAL (document types and other non-service
 * items may be missing). A fallback that fails or adds nothing never changes the status.
 *
 * <p>A folder that cannot be read is skipped and recorded; failing to read the package root fails the package. AUTH
 * and TLS failures are rethrown because they affect the whole scan.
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
		boolean guardFired = false;
		boolean capHit = false;
		int foldersSeen = 0;
		int folderLimit = Math.max(artifactLimit, 100_000); // folders are not items but must stay bounded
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
			String signature;
			try {
				NodeListing listing = connector.listNodes(pkg.name(), ns, ns, cancel);
				children = listing.records();
				signature = signature(listing);
				if (signature != null && !ns.isEmpty() && children.size() >= 2
						&& repeatsAncestor(ns, signature, listingSignatures)) {
					// Possibly the server ignored the folder parameter. Ask once more with the short name; only if the
					// answer is still an ancestor's listing is the folder given up.
					NodeListing retry = null;
					String shortName = ns.substring(ns.lastIndexOf('.') + 1);
					if (!shortName.equals(ns)) {
						try {
							retry = connector.listNodes(pkg.name(), shortName, ns, cancel);
						} catch (ConnectorException re) {
							if (cancel.isCancelled() || re.kind() == ErrorKind.AUTH || re.kind() == ErrorKind.TLS) {
								throw re;
							}
						}
					}
					String retrySig = retry == null ? null : signature(retry);
					if (retry != null && retrySig != null && !repeatsAncestor(ns, retrySig, listingSignatures)) {
						children = retry.records();
						signature = retrySig;
					} else {
						skipped.add(ns);
						guardFired = true;
						firstProblem = firstProblem.isEmpty() ? "folder '" + ns
								+ "': listing identical to its parent's (server ignores the folder parameter?)"
								: firstProblem;
						continue;
					}
				}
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
					foldersSeen++;
					stack.push(new String[] { qn, Integer.toString(depth + 1) });
					if (foldersSeen >= folderLimit) {
						limitHit = true;
						capHit = true;
						firstProblem = firstProblem.isEmpty() ? "folder limit " + folderLimit + " reached"
								: firstProblem;
						break;
					}
				} else {
					records.put(qn, enrichment.apply(r));
					if (records.size() >= artifactLimit) {
						limitHit = true;
						capHit = true;
						firstProblem = firstProblem.isEmpty() ? "artifact limit " + artifactLimit + " reached"
								: firstProblem;
						break;
					}
				}
			}
			if (capHit) {
				for (String[] rest : stack) {
					skipped.add(rest[0]);
				}
				// the folder being listed may be incomplete too
				skipped.add(ns);
				break;
			}
		}
		String fallbackNote = null;
		if (!limitHit && (records.isEmpty() || guardFired)) {
			fallbackNote = fallback(pkg, cancel, records, skipped, artifactLimit);
			if (cancel.isCancelled()) {
				return outcome(pkg, ScanStatus.CANCELLED, records, skipped, "cancelled", t0, null);
			}
		}
		for (ArtifactRecord s : enrichment.scheduleRecordsFor(profileId, pkg.name(),
				new ArrayList<>(records.values()))) {
			records.put(s.id().qualifiedName(), s);
		}
		if (fallbackNote != null) {
			String msg = fallbackNote;
			if (!firstProblem.isEmpty()) {
				msg += "; first problem: " + firstProblem;
			}
			return outcome(pkg, ScanStatus.PARTIAL, records, skipped, msg, t0, null);
		}
		if (skipped.isEmpty() && !limitHit) {
			return outcome(pkg, ScanStatus.SUCCESS, records, skipped, "", t0, null);
		}
		return outcome(pkg, ScanStatus.PARTIAL, records, skipped,
				skipped.size() + " folder(s) not read; first problem: " + firstProblem, t0, null);
	}

	static final String FALLBACK_MESSAGE = "package contents derived from packageInfo; document types and other "
			+ "non-service items may be missing";

	/**
	 * Merges the services of {@code packageInfo} into {@code records} (walked items win). Returns the PARTIAL message
	 * if at least one service was added, else null; every failure of the fallback is swallowed.
	 */
	private String fallback(PackageInfo pkg, CancellationToken cancel, Map<String, ArtifactRecord> records,
			List<String> skipped, int artifactLimit) {
		List<String> names;
		try {
			names = connector.listPackageServices(pkg.name(), cancel);
		} catch (ConnectorException e) {
			return null;
		}
		int added = 0;
		for (String n : names) {
			if (records.containsKey(n) || records.size() >= artifactLimit) {
				continue;
			}
			int colon = n.indexOf(':');
			String ns = colon >= 0 ? n.substring(0, colon) : "";
			String shortName = colon >= 0 ? n.substring(colon + 1) : n;
			if (shortName.isEmpty()) {
				continue;
			}
			ArtifactRecord r = ArtifactRecord.builder(new ArtifactId(profileId, pkg.name(), n), shortName)
					.namespace(ns).parentFolder(ns).type(ArtifactType.SERVICE_OTHER).extra("source", "packageInfo")
					.build();
			records.put(n, enrichment.apply(r));
			added++;
		}
		if (added == 0) {
			return null;
		}
		if (skipped.isEmpty()) {
			skipped.add(""); // previously indexed non-service items of this package stay
		}
		return FALLBACK_MESSAGE;
	}

	/** Fingerprint of a listing; null for listings too small to compare. */
	private static String signature(NodeListing l) {
		if (l.records().size() < 2) {
			return null;
		}
		if (l.digest() != null) {
			return "D" + l.digest();
		}
		List<String> parts = new ArrayList<>(l.records().size());
		for (ArtifactRecord r : l.records()) {
			parts.add((r.type().equals(ArtifactType.FOLDER) ? "F" : "L") + r.id().qualifiedName());
		}
		java.util.Collections.sort(parts);
		return "Q" + String.join("\u0001", parts);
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
