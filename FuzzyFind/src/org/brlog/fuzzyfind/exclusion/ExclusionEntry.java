package org.brlog.fuzzyfind.exclusion;

import java.util.Objects;

/** One user supplied exclusion regular expression plus its enable switch. Immutable. */
public final class ExclusionEntry {
	private final String pattern;
	private final boolean enabled;

	public ExclusionEntry(String pattern, boolean enabled) {
		this.pattern = Objects.requireNonNull(pattern, "pattern");
		this.enabled = enabled;
	}

	public static ExclusionEntry enabled(String pattern) {
		return new ExclusionEntry(pattern, true);
	}

	/** The regular expression exactly as typed (matched against the WHOLE package name). */
	public String pattern() {
		return pattern;
	}

	public boolean isEnabled() {
		return enabled;
	}

	public ExclusionEntry withEnabled(boolean v) {
		return new ExclusionEntry(pattern, v);
	}

	public ExclusionEntry withPattern(String p) {
		return new ExclusionEntry(p, enabled);
	}

	@Override
	public boolean equals(Object o) {
		if (this == o) {
			return true;
		}
		if (!(o instanceof ExclusionEntry)) {
			return false;
		}
		ExclusionEntry e = (ExclusionEntry) o;
		return enabled == e.enabled && pattern.equals(e.pattern);
	}

	@Override
	public int hashCode() {
		return Objects.hash(pattern, enabled);
	}

	@Override
	public String toString() {
		return (enabled ? "+" : "-") + pattern; //$NON-NLS-1$ //$NON-NLS-2$
	}
}
