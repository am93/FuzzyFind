package org.brlog.fuzzyfind.scan;

/** Thrown by {@link ScanService#start(String)} when the profile's scan lock is held. */
public class ScanAlreadyRunningException extends IllegalStateException {
	private static final long serialVersionUID = 1L;

	public ScanAlreadyRunningException(String profileId) {
		super("A scan is already running for profile " + profileId);
	}
}
