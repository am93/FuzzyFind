package org.brlog.fuzzyfind.discovery;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.brlog.fuzzyfind.model.PackageInfo;
import org.brlog.fuzzyfind.model.PackageScanResult;
import org.brlog.fuzzyfind.model.ScanStatus;

/** Summary of one discovery run (artifacts were already delivered through the {@link DiscoveryListener}). */
public final class DiscoveryResult {
	private final ScanStatus status;
	private final List<PackageInfo> packages;
	private final List<PackageScanResult> packageResults;
	private final List<String> skippedPackages;
	private final List<String> errors;

	public DiscoveryResult(ScanStatus status, List<PackageInfo> packages, List<PackageScanResult> packageResults,
			List<String> skippedPackages, List<String> errors) {
		this.status = status;
		this.packages = Collections.unmodifiableList(new ArrayList<>(packages));
		this.packageResults = Collections.unmodifiableList(new ArrayList<>(packageResults));
		this.skippedPackages = Collections.unmodifiableList(new ArrayList<>(skippedPackages));
		this.errors = Collections.unmodifiableList(new ArrayList<>(errors));
	}

	public ScanStatus status() {
		return status;
	}

	/** Every package the server listed. */
	public List<PackageInfo> packages() {
		return packages;
	}

	public List<PackageScanResult> packageResults() {
		return packageResults;
	}

	public List<String> skippedPackages() {
		return skippedPackages;
	}

	/** Scrubbed messages: fatal errors and unavailable optional enrichments. */
	public List<String> errors() {
		return errors;
	}
}
