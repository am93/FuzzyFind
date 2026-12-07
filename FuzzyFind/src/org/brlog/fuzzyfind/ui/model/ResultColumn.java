package org.brlog.fuzzyfind.ui.model;

import java.util.Comparator;

import org.brlog.fuzzyfind.search.ScoredArtifact;

/** Result table columns with their comparators. */
public enum ResultColumn {
	NAME("Name", 260, Comparator.comparing((ScoredArtifact s) -> s.record().displayName().toLowerCase())),
	TYPE("Type", 130, Comparator.comparing((ScoredArtifact s) -> s.record().type().displayName().toLowerCase())),
	PACKAGE("Package", 140, Comparator.comparing((ScoredArtifact s) -> s.record().id().packageName().toLowerCase())),
	NAMESPACE("Namespace / path", 220, Comparator.comparing((ScoredArtifact s) -> s.record().namespace().toLowerCase())),
	DESCRIPTION("Description", 260, Comparator.comparing((ScoredArtifact s) -> s.record().description().toLowerCase()));

	private final String title;
	private final int width;
	private final Comparator<ScoredArtifact> comparator;

	ResultColumn(String title, int width, Comparator<ScoredArtifact> comparator) {
		this.title = title;
		this.width = width;
		this.comparator = comparator;
	}

	public String title() {
		return title;
	}

	public int defaultWidth() {
		return width;
	}

	public Comparator<ScoredArtifact> comparator() {
		return comparator;
	}
}
