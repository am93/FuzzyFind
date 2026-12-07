package org.brlog.fuzzyfind.ui.open;

import java.util.Objects;

/** Outcome of {@link ArtifactOpener#open}. */
public final class OpenResult {
	private final boolean opened;
	private final String message;

	private OpenResult(boolean opened, String message) {
		this.opened = opened;
		this.message = Objects.requireNonNull(message);
	}

	public static OpenResult opened() {
		return new OpenResult(true, "");
	}

	public static OpenResult unsupported(String message) {
		return new OpenResult(false, message);
	}

	public boolean isOpened() {
		return opened;
	}

	/** User-visible explanation when not opened; never contains credentials. */
	public String message() {
		return message;
	}
}
