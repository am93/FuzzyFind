package org.brlog.fuzzyfind.discovery;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.brlog.fuzzyfind.connector.ConnectorException;
import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.PackageInfo;
import org.brlog.fuzzyfind.model.ScanStatus;

/**
 * What scanning one package produced. How the index layer keeps previous data (the index contract has no "carry over"
 * operation, so the scan service does it):
 * <ul>
 * <li>SUCCESS: {@link #records()} are the complete new content of the package.</li>
 * <li>PARTIAL: {@link #records()} plus the previous artifacts located under {@link #skippedNamespaces()}.</li>
 * <li>FAILED: nothing usable was read; the previous artifacts of the package are kept entirely.</li>
 * <li>CANCELLED: the scan is ending; nothing is committed.</li>
 * </ul>
 */
public final class PackageOutcome {
	private final PackageInfo info;
	private final ScanStatus status;
	private final List<ArtifactRecord> records;
	private final List<String> skippedNamespaces;
	private final String message;
	private final long durationMillis;
	private final ConnectorException.ErrorKind errorKind;

	public PackageOutcome(PackageInfo info, ScanStatus status, List<ArtifactRecord> records,
			List<String> skippedNamespaces, String message, long durationMillis,
			ConnectorException.ErrorKind errorKind) {
		this.info = info;
		this.status = status;
		this.records = Collections.unmodifiableList(new ArrayList<>(records));
		this.skippedNamespaces = Collections.unmodifiableList(new ArrayList<>(skippedNamespaces));
		this.message = message == null ? "" : message;
		this.durationMillis = durationMillis;
		this.errorKind = errorKind;
	}

	public PackageInfo info() {
		return info;
	}

	public ScanStatus status() {
		return status;
	}

	public List<ArtifactRecord> records() {
		return records;
	}

	/** Dotted folder namespaces that could not be read (their subtrees are unknown). */
	public List<String> skippedNamespaces() {
		return skippedNamespaces;
	}

	/** Scrubbed detail, empty on success. */
	public String message() {
		return message;
	}

	public long durationMillis() {
		return durationMillis;
	}

	/** Kind of the failure that made the package FAILED, else null. */
	public ConnectorException.ErrorKind errorKind() {
		return errorKind;
	}
}
