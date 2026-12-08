package org.brlog.fuzzyfind.exclusion;

import java.util.concurrent.TimeUnit;

/**
 * ReDoS guard: a {@link CharSequence} over a string that throws {@link MatchBudgetExceededException} once the regex
 * engine has read more than {@code maxSteps} characters (calls of {@link #charAt}) or run longer than the time budget.
 * One instance per match attempt; not thread-safe.
 */
public final class BudgetedCharSequence implements CharSequence {
	public static final long DEFAULT_MAX_STEPS = 1_000_000L;
	public static final long DEFAULT_MAX_NANOS = TimeUnit.MILLISECONDS.toNanos(50);

	private final String text;
	private final long maxSteps;
	private final long deadline;
	private long steps;

	public BudgetedCharSequence(String text) {
		this(text, DEFAULT_MAX_STEPS, DEFAULT_MAX_NANOS);
	}

	public BudgetedCharSequence(String text, long maxSteps, long maxNanos) {
		this.text = text;
		this.maxSteps = maxSteps;
		this.deadline = System.nanoTime() + maxNanos;
	}

	@Override
	public int length() {
		return text.length();
	}

	@Override
	public char charAt(int index) {
		steps++;
		if (steps > maxSteps) {
			throw new MatchBudgetExceededException("step budget of " + maxSteps + " exceeded"); //$NON-NLS-1$ //$NON-NLS-2$
		}
		if ((steps & 0x3FF) == 0 && System.nanoTime() - deadline > 0) {
			throw new MatchBudgetExceededException("time budget exceeded"); //$NON-NLS-1$
		}
		return text.charAt(index);
	}

	@Override
	public CharSequence subSequence(int start, int end) {
		return text.substring(start, end);
	}

	@Override
	public String toString() {
		return text;
	}
}
