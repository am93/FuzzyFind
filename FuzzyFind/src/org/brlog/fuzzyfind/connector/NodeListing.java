package org.brlog.fuzzyfind.connector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.brlog.fuzzyfind.model.ArtifactRecord;

/** One folder listing: the mapped children plus a digest of the raw answer (null when the connector has none). */
public final class NodeListing {
	private final List<ArtifactRecord> records;
	private final String digest;

	public NodeListing(List<ArtifactRecord> records, String digest) {
		this.records = Collections.unmodifiableList(new ArrayList<>(records));
		this.digest = digest;
	}

	public List<ArtifactRecord> records() {
		return records;
	}

	/** Digest of the raw response body; two listings with the same digest are byte-for-byte identical answers. */
	public String digest() {
		return digest;
	}
}
