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
	private final List<String> excludedPackages;
	private final List<String> errors;

	public DiscoveryResult(ScanStatus status, List<PackageInfo> packages, List<PackageScanResult> packageResults,
			List<String> skippedPackages, List<String> errors) {
		this(status, packages, packageResults, skippedPackages, List.of(), errors);
	}

	public DiscoveryResult(ScanStatus status, List<PackageInfo> packages, List<PackageScanResult> packageResults,
			List<String> skippedPackages, List<String> excludedPackages, List<String> errors) {
		this.excludedPackages = Collections.unmodifiableList(new ArrayList<>(excludedPackages));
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

	/** Disabled packages (not scanned, previous artifacts kept). */
	public List<String> skippedPackages() {
		return skippedPackages;
	}

	/** Packages dropped by exclusion rules (not scanned, previous artifacts NOT kept). */
	public List<String> excludedPackages() {
		return excludedPackages;
	}

	/** Scrubbed messages: fatal errors and unavailable optional enrichments. */
	public List<String> errors() {
		return errors;
	}
}
