package org.brlog.fuzzyfind.exclusion;

/** Thrown from {@link BudgetedCharSequence} when a regex match uses more steps or time than allowed. */
public final class MatchBudgetExceededException extends RuntimeException {
	private static final long serialVersionUID = 1L;

	public MatchBudgetExceededException(String message) {
		super(message, null, false, false); // no stack trace: thrown on a hot path
	}
}
