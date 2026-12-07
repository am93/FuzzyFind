package org.brlog.fuzzyfind.model;

/** Outcome of a scan of one package or of a whole profile. */
public enum ScanStatus {
	/** Everything requested was read. */
	SUCCESS,
	/** Some packages or nodes failed or were skipped; the data read is usable. */
	PARTIAL,
	/** Nothing usable was read (e.g. authentication failure); a failed scan must never replace a good index. */
	FAILED,
	/** Cancelled by the user; a cancelled scan must never replace a good index. */
	CANCELLED;

	/** True if the produced generation may be committed as the current index (SUCCESS or PARTIAL). */
	public boolean isCommittable() {
		return this == SUCCESS || this == PARTIAL;
	}
}
