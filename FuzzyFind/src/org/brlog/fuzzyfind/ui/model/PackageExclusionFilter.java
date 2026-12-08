package org.brlog.fuzzyfind.ui.model;

import org.brlog.fuzzyfind.exclusion.PackageExclusions;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.search.SearchFilter;

/** View-level filter: hides artifacts of packages that currently match the exclusion rules, even before a rescan. */
public final class PackageExclusionFilter implements SearchFilter {
	/** Stable filter id. */
	public static final String ID = "excludedPackages"; //$NON-NLS-1$

	private final PackageExclusions exclusions;

	public PackageExclusionFilter(PackageExclusions exclusions) {
		this.exclusions = exclusions;
	}

	@Override
	public String id() {
		return ID;
	}

	@Override
	public boolean accepts(ArtifactRecord record) {
		return !exclusions.isExcluded(record.id().packageName());
	}
}
