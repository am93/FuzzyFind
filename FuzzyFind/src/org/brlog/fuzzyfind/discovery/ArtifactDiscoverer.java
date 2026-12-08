package org.brlog.fuzzyfind.discovery;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.brlog.fuzzyfind.connector.CancellationToken;
import org.brlog.fuzzyfind.connector.ConnectorException;
import org.brlog.fuzzyfind.connector.ConnectorException.ErrorKind;
import org.brlog.fuzzyfind.connector.CredentialScrubber;
import org.brlog.fuzzyfind.connector.IsConnector;
import org.brlog.fuzzyfind.connector.IsEnrichmentSource;
import org.brlog.fuzzyfind.connector.ScheduledTask;
import org.brlog.fuzzyfind.exclusion.PackageExclusions;
import org.brlog.fuzzyfind.model.PackageInfo;
import org.brlog.fuzzyfind.model.PackageScanResult;
import org.brlog.fuzzyfind.model.ScanStatus;
import org.brlog.fuzzyfind.model.ServerProfile;

/**
 * Enumerates packages (dropping excluded ones BEFORE any request for them, and disabled ones) and scans each with {@link PackageScanner}. Results are
 * handed to a {@link DiscoveryListener} package by package; this class never touches the index. Failure policy:
 * per-package problems (FORBIDDEN, TIMEOUT, PROTOCOL, UNSUPPORTED, isolated NETWORK) mark that package and go on;
 * AUTH or TLS anywhere, or several unreachable packages in a row, abort the scan as FAILED.
 */
public final class ArtifactDiscoverer {
	private final DiscoveryOptions options;

	public ArtifactDiscoverer(DiscoveryOptions options) {
		this.options = options == null ? DiscoveryOptions.defaults() : options;
	}

	/** Only the profile's explicit exclusion list applies. */
	public DiscoveryResult discover(IsConnector connector, ServerProfile profile, CancellationToken cancel,
			DiscoveryListener listener) {
		return discover(connector, profile, PackageExclusions.forProfile(List.of(), profile), cancel, listener);
	}

	/**
	 * @param exclusions packages to leave out entirely (profile list plus global regexes, see
	 *                   {@link PackageExclusions#forProfile}); they get no listing request and are reported through
	 *                   {@link DiscoveryListener#packageExcluded} / {@link DiscoveryResult#excludedPackages()}
	 */
	public DiscoveryResult discover(IsConnector connector, ServerProfile profile, PackageExclusions exclusions,
			CancellationToken cancel, DiscoveryListener listener) {
		List<String> errors = new ArrayList<>();
		List<PackageScanResult> results = new ArrayList<>();
		List<String> skippedNames = new ArrayList<>();
		List<String> excludedNames = new ArrayList<>();

		List<PackageInfo> all;
		try {
			all = connector.listPackages(cancel);
		} catch (ConnectorException e) {
			ScanStatus st = cancel.isCancelled() ? ScanStatus.CANCELLED : ScanStatus.FAILED;
			if (st == ScanStatus.FAILED) {
				errors.add("Listing packages failed (" + e.kind() + "): " + e.getMessage());
			}
			return new DiscoveryResult(st, Collections.emptyList(), results, skippedNames, excludedNames, errors);
		}
		if (all.isEmpty()) {
			errors.add("The server returned no packages (wrong response format, or no permission to list them).");
			return new DiscoveryResult(ScanStatus.FAILED, all, results, skippedNames, excludedNames, errors);
		}

		List<PackageInfo> toScan = new ArrayList<>();
		for (PackageInfo p : all) {
			java.util.Optional<String> why = exclusions.reason(p.name());
			if (why.isPresent()) {
				excludedNames.add(p.name());
				listener.packageExcluded(p, why.get());
			} else if (!p.enabled()) {
				skippedNames.add(p.name());
				listener.packageSkipped(p, "package is disabled");
			} else {
				toScan.add(p);
			}
		}
		errors.addAll(exclusions.warnings());
		if (!excludedNames.isEmpty() && excludedNames.size() == all.size()) {
			errors.add("All " + all.size() + " packages are excluded by the exclusion rules; nothing was scanned and the index is now empty.");
		}
		listener.packagesListed(toScan.size(), skippedNames.size());

		Enrichment enrichment = options.enrichment() ? fetchEnrichment(connector, cancel, errors) : Enrichment.NONE;
		if (cancel.isCancelled()) {
			return new DiscoveryResult(ScanStatus.CANCELLED, all, results, skippedNames, excludedNames, errors);
		}

		PackageScanner scanner = new PackageScanner(connector, profile.id(), options, enrichment);
		TypeResolver resolver = options.resolveTypes() && options.maxTypeRequests() > 0
				? new TypeResolver(connector, options.maxTypeRequests())
				: null;
		int done = 0;
		int networkStreak = 0;
		int failedPackages = 0;
		int problemPackages = 0;
		ScanStatus overall = null;
		long totalArtifacts = 0;
		boolean totalCapHit = false;
		for (PackageInfo pkg : toScan) {
			if (cancel.isCancelled()) {
				overall = ScanStatus.CANCELLED;
				break;
			}
			listener.packageStarted(pkg, done, toScan.size());
			long budget = options.maxTotalArtifacts() - totalArtifacts;
			if (budget <= 0) {
				// memory bound reached: do not read this package; FAILED makes the scan keep its previous artifacts
				totalCapHit = true;
				String msg = "not scanned: total artifact limit " + options.maxTotalArtifacts() + " reached";
				results.add(new PackageScanResult(pkg.name(), ScanStatus.FAILED, 0, 0, msg));
				listener.packageFinished(new PackageOutcome(pkg, ScanStatus.FAILED, Collections.emptyList(),
						Collections.emptyList(), msg, 0, null));
				failedPackages++;
				problemPackages++;
				done++;
				continue;
			}
			PackageOutcome o;
			try {
				o = scanner.scan(pkg, cancel, (int) Math.min(options.maxArtifactsPerPackage(), budget));
			} catch (ConnectorException e) {
				errors.add("Scan aborted at package '" + pkg.name() + "' (" + e.kind() + "): " + e.getMessage());
				overall = ScanStatus.FAILED;
				break;
			}
			if (o.status() == ScanStatus.CANCELLED) {
				overall = ScanStatus.CANCELLED;
				break;
			}
			if (resolver != null && (o.status() == ScanStatus.SUCCESS || o.status() == ScanStatus.PARTIAL)) {
				try {
					o = resolver.resolve(o, cancel, listener);
				} catch (ConnectorException e) {
					errors.add("Scan aborted while resolving types in package '" + pkg.name() + "' (" + e.kind() + "): "
							+ e.getMessage());
					overall = ScanStatus.FAILED;
					break;
				}
				if (cancel.isCancelled()) {
					overall = ScanStatus.CANCELLED;
					break;
				}
			}
			results.add(new PackageScanResult(pkg.name(), o.status(), o.records().size(), o.durationMillis(),
					o.message()));
			listener.packageFinished(o);
			totalArtifacts += o.records().size();
			if (totalArtifacts >= options.maxTotalArtifacts()) {
				totalCapHit = true;
			}
			done++;
			if (o.status() == ScanStatus.FAILED) {
				failedPackages++;
				problemPackages++;
				errors.add("Package '" + pkg.name() + "' failed: " + o.message());
				networkStreak = o.errorKind() == ErrorKind.NETWORK ? networkStreak + 1 : 0;
				if (networkStreak >= options.maxConsecutiveNetworkFailures()) {
					errors.add("Server unreachable: " + networkStreak + " packages in a row failed with network errors.");
					overall = ScanStatus.FAILED;
					break;
				}
			} else {
				networkStreak = 0;
				if (o.status() == ScanStatus.PARTIAL) {
					problemPackages++;
				}
			}
		}
		if (overall == null) {
			if (!toScan.isEmpty() && failedPackages == toScan.size()) {
				overall = ScanStatus.FAILED;
			} else if (problemPackages > 0) {
				overall = ScanStatus.PARTIAL;
			} else {
				overall = ScanStatus.SUCCESS;
			}
			if (totalCapHit) {
				errors.add("Total artifact limit of " + options.maxTotalArtifacts()
						+ " reached; the remaining packages (if any) were not scanned and keep their previous artifacts.");
				if (overall == ScanStatus.FAILED) {
					overall = ScanStatus.PARTIAL; // some packages were read; only the budget ran out
				}
			}
			if (resolver != null) {
				errors.addAll(resolver.notes());
			}
			if (enrichment.unattributed() > 0) {
				errors.add(enrichment.unattributed()
						+ " scheduled task(s) reference services outside the scanned packages and were not indexed.");
			}
		}
		return new DiscoveryResult(overall, all, results, skippedNames, excludedNames, errors);
	}

	/** Each optional listing fails independently; failure only adds a line to {@code errors}. */
	private Enrichment fetchEnrichment(IsConnector connector, CancellationToken cancel, List<String> errors) {
		if (!(connector instanceof IsEnrichmentSource)) {
			return Enrichment.NONE;
		}
		IsEnrichmentSource src = (IsEnrichmentSource) connector;
		Map<String, Map<String, String>> triggers = Collections.emptyMap();
		Map<String, Map<String, String>> connections = Collections.emptyMap();
		List<ScheduledTask> tasks = Collections.emptyList();
		if (!cancel.isCancelled()) {
			try {
				triggers = src.triggerDetails(cancel);
			} catch (ConnectorException e) {
				errors.add(unavailable("trigger state", e));
			}
		}
		if (!cancel.isCancelled()) {
			try {
				tasks = src.scheduledTasks(cancel);
			} catch (ConnectorException e) {
				errors.add(unavailable("scheduled tasks", e));
			}
		}
		if (!cancel.isCancelled()) {
			try {
				connections = src.adapterConnectionDetails(cancel);
			} catch (ConnectorException e) {
				errors.add(unavailable("adapter connection state", e));
			}
		}
		return new Enrichment(triggers, connections, tasks);
	}

	private static String unavailable(String what, ConnectorException e) {
		return CredentialScrubber.scrub("Unavailable (not indexed): " + what + " - " + e.kind() + ": " + e.getMessage());
	}
}
