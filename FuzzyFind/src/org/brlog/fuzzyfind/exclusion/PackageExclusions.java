package org.brlog.fuzzyfind.exclusion;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import org.brlog.fuzzyfind.model.ServerProfile;

/**
 * Decides which packages are excluded: the profile's explicit package names OR any enabled global regular expression.
 * Regexes must match the WHOLE package name ({@code Matcher.matches()}), case-sensitively unless they contain an
 * inline flag such as {@code (?i)}. Matching runs on a {@link BudgetedCharSequence}: a pattern that exceeds its budget
 * is treated as "no match", is switched off for the rest of this instance's life and produces a warning in
 * {@link #warnings()} (never a silent ignore). Invalid patterns are skipped with a warning, never an exception.
 *
 * <p>Thread-safe; results are memoized per package name, so one instance should be created per decision context
 * (a scan, a view load) and dropped afterwards.
 */
public final class PackageExclusions {
	private static final int MEMO_LIMIT = 200_000;
	/**
	 * Cumulative wall-clock budget for ALL regex matching of one instance (one scan / view load): once spent, regex
	 * rules no longer match (a warning is raised) so that a pathological pattern multiplied by many packages cannot
	 * stall the scan thread.
	 */
	public static final long DEFAULT_TOTAL_BUDGET_NANOS = java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
	private static final PackageExclusions NONE = new PackageExclusions(List.of(), Set.of(), DEFAULT_TOTAL_BUDGET_NANOS);

	private final long totalBudgetNanos;
	private final java.util.concurrent.atomic.AtomicLong spentNanos = new java.util.concurrent.atomic.AtomicLong();
	private volatile boolean budgetWarned;

	private final Set<String> explicit;
	private final List<Rule> rules = new ArrayList<>();
	private final List<String> warnings = new CopyOnWriteArrayList<>();
	private final ConcurrentHashMap<String, Boolean> memo = new ConcurrentHashMap<>();

	private static final class Rule {
		final ExclusionEntry entry;
		final Pattern pattern;
		volatile boolean timedOut;

		Rule(ExclusionEntry entry, Pattern pattern) {
			this.entry = entry;
			this.pattern = pattern;
		}
	}

	private PackageExclusions(List<ExclusionEntry> entries, Collection<String> explicit, long totalBudgetNanos) {
		this.totalBudgetNanos = totalBudgetNanos;
		this.explicit = Collections.unmodifiableSet(new LinkedHashSet<>(explicit));
		for (ExclusionEntry e : entries) {
			if (!e.isEnabled()) {
				continue;
			}
			Optional<String> bad = ExclusionValidator.validate(e.pattern());
			if (bad.isPresent()) {
				warnings.add("Exclusion pattern '" + e.pattern() + "' is ignored: " + bad.get()); //$NON-NLS-1$ //$NON-NLS-2$
				continue;
			}
			try {
				rules.add(new Rule(e, Pattern.compile(e.pattern())));
			} catch (PatternSyntaxException ex) {
				warnings.add("Exclusion pattern '" + e.pattern() + "' is ignored: " + ex.getDescription()); //$NON-NLS-1$ //$NON-NLS-2$
			}
		}
	}

	/** Nothing is excluded. */
	public static PackageExclusions none() {
		return NONE;
	}

	/** @param explicit exact package names (the profile's exclusion list); may be empty */
	public static PackageExclusions of(List<ExclusionEntry> entries, Collection<String> explicit) {
		if ((entries == null || entries.isEmpty()) && (explicit == null || explicit.isEmpty())) {
			return NONE;
		}
		return new PackageExclusions(entries == null ? List.of() : entries, explicit == null ? Set.of() : explicit,
				DEFAULT_TOTAL_BUDGET_NANOS);
	}

	/** As {@link #of(List, Collection)} with an explicit cumulative regex time budget in nanoseconds. */
	public static PackageExclusions withTotalBudget(List<ExclusionEntry> entries, Collection<String> explicit, long totalBudgetNanos) {
		return new PackageExclusions(entries == null ? List.of() : entries, explicit == null ? Set.of() : explicit,
				totalBudgetNanos);
	}

	/** Global regex entries plus the profile's explicit list. */
	public static PackageExclusions forProfile(List<ExclusionEntry> entries, ServerProfile profile) {
		return of(entries, profile == null ? Set.of() : profile.excludedPackages());
	}

	/** True if there is at least one explicit name or usable regex. */
	public boolean hasRules() {
		return !explicit.isEmpty() || !rules.isEmpty();
	}

	public boolean isExcluded(String packageName) {
		if (!hasRules()) {
			return false;
		}
		Boolean m = memo.get(packageName);
		if (m != null) {
			return m;
		}
		boolean r = reason(packageName).isPresent();
		if (memo.size() < MEMO_LIMIT) {
			memo.put(packageName, r);
		}
		return r;
	}

	/** Why the package is excluded ("excluded by profile" or the first matching pattern); empty if it is not. */
	public Optional<String> reason(String packageName) {
		if (explicit.contains(packageName)) {
			return Optional.of("excluded by profile"); //$NON-NLS-1$
		}
		for (Rule r : rules) {
			if (matches(r, packageName)) {
				return Optional.of("excluded by pattern " + r.entry.pattern()); //$NON-NLS-1$
			}
		}
		return Optional.empty();
	}

	/** Every enabled, usable regex entry that matches the name (for the preference page's test area). */
	public List<ExclusionEntry> matchingEntries(String packageName) {
		List<ExclusionEntry> out = new ArrayList<>();
		for (Rule r : rules) {
			if (matches(r, packageName)) {
				out.add(r.entry);
			}
		}
		return out;
	}

	/** True if the name is in the explicit (profile) list. */
	public boolean isExplicitlyExcluded(String packageName) {
		return explicit.contains(packageName);
	}

	private boolean matches(Rule r, String name) {
		if (r.timedOut) {
			return false;
		}
		if (spentNanos.get() > totalBudgetNanos) {
			if (!budgetWarned) {
				budgetWarned = true;
				warnings.add("Exclusion patterns were switched off for the rest of this pass because matching used up " //$NON-NLS-1$
						+ "its total time budget (" + java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(totalBudgetNanos) //$NON-NLS-1$
						+ " ms); remaining names are treated as not matching. Please simplify the patterns."); //$NON-NLS-1$
			}
			return false;
		}
		long t0 = System.nanoTime();
		try {
			return r.pattern.matcher(new BudgetedCharSequence(name)).matches();
		} catch (MatchBudgetExceededException | StackOverflowError e) {
			r.timedOut = true;
			warnings.add("Exclusion pattern '" + r.entry.pattern() + "' was aborted because matching the package name '" //$NON-NLS-1$ //$NON-NLS-2$
					+ name + "' took too long (possible catastrophic backtracking). It is treated as not matching; " //$NON-NLS-1$
					+ "please simplify it."); //$NON-NLS-1$
			return false;
		} finally {
			spentNanos.addAndGet(System.nanoTime() - t0);
		}
	}

	/**
	 * Human readable problems found so far: patterns that could not be compiled and patterns that ran out of budget.
	 * Grows while names are matched, so read it AFTER matching.
	 */
	public List<String> warnings() {
		return Collections.unmodifiableList(new ArrayList<>(warnings));
	}

	/** How many of the given names are excluded. */
	public int countExcluded(Collection<String> names) {
		int n = 0;
		for (String s : names) {
			if (isExcluded(s)) {
				n++;
			}
		}
		return n;
	}
}
