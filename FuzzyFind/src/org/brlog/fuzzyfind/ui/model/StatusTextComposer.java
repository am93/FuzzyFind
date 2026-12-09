package org.brlog.fuzzyfind.ui.model;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import org.brlog.fuzzyfind.connector.CredentialScrubber;
import org.brlog.fuzzyfind.model.PackageScanResult;
import org.brlog.fuzzyfind.model.ScanReport;
import org.brlog.fuzzyfind.model.ScanStatus;
import org.brlog.fuzzyfind.scan.ScanProgress;

/** Composes the status line and its tooltip. Pure; no SWT. Never receives or prints credentials. */
public final class StatusTextComposer {
	/** Connection state of the selected server as far as it is known (the view never keeps a session). */
	public enum Connection {
		NO_SERVER("No server selected"), //$NON-NLS-1$
		NOT_TESTED("Not connected"), //$NON-NLS-1$
		TESTING("Testing connection..."), //$NON-NLS-1$
		CONNECTED("Connected"), //$NON-NLS-1$
		FAILED("Connection failed"); //$NON-NLS-1$

		private final String text;

		Connection(String text) {
			this.text = text;
		}

		public String text() {
			return text;
		}
	}

	private StatusTextComposer() {
	}

	/**
	 * One-line status. {@code report} is the last known scan (may be null); {@code itemCount} (folders excluded) is -1
	 * if there is no index.
	 */
	public static String compose(Connection connection, ScanReport report, int itemCount, ZoneId zone) {
		List<String> parts = new ArrayList<>();
		parts.add(connection.text());
		if (itemCount < 0) {
			parts.add("No index"); //$NON-NLS-1$
		} else {
			parts.add("Indexed: " + itemCount + (itemCount == 1 ? " item" : " items")); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		}
		if (report != null) {
			parts.add("Last scan " + ArtifactFormat.formatTime(report.endedAt(), zone)); //$NON-NLS-1$
			parts.add(scanStatusText(report));
			if (report.status() == ScanStatus.PARTIAL || report.status() == ScanStatus.FAILED) {
				int n = problemLines(report).size();
				parts.add("!! SCAN " + report.status().name() + ": " + n + (n == 1 ? " problem" : " problems") //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
						+ " - hover for details, View menu > Copy scan report"); //$NON-NLS-1$
			}
		}
		return String.join("  |  ", parts); //$NON-NLS-1$
	}

	/** Success / Partial (N packages failed) / Failed / Cancelled. */
	public static String scanStatusText(ScanReport report) {
		switch (report.status()) {
		case SUCCESS:
			return "Success"; //$NON-NLS-1$
		case PARTIAL:
			int n = report.problemPackages();
			return "Partial (" + n + (n == 1 ? " package failed)" : " packages failed)"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		case FAILED:
			return "Failed"; //$NON-NLS-1$
		case CANCELLED:
			return "Cancelled"; //$NON-NLS-1$
		default:
			return report.status().name();
		}
	}

	/** Problem lines of a scan: every package that did not succeed, then every error message. */
	public static List<String> problemLines(ScanReport report) {
		List<String> lines = new ArrayList<>();
		if (report == null) {
			return lines;
		}
		for (PackageScanResult r : report.packageResults()) {
			if (r.status() != ScanStatus.SUCCESS) {
				lines.add(r.packageName() + ": " + r.status() //$NON-NLS-1$
						+ (r.message().isEmpty() ? "" : " - " + r.message())); //$NON-NLS-1$ //$NON-NLS-2$
			}
		}
		lines.addAll(report.errors());
		return lines;
	}

	/**
	 * Tooltip: a header with the total count, the first {@code maxLines} problem lines and the number of remaining
	 * ones; empty when there is nothing to report.
	 */
	public static String tooltip(ScanReport report, int maxLines) {
		List<String> lines = problemLines(report);
		if (lines.isEmpty()) {
			return ""; //$NON-NLS-1$
		}
		StringBuilder sb = new StringBuilder();
		int shown = Math.min(maxLines, lines.size());
		sb.append("Last scan ").append(report.status().name()).append(": ").append(lines.size()) //$NON-NLS-1$ //$NON-NLS-2$
				.append(lines.size() == 1 ? " problem" : " problems").append('\n'); //$NON-NLS-1$ //$NON-NLS-2$
		for (int i = 0; i < shown; i++) {
			sb.append(lines.get(i)).append('\n');
		}
		if (lines.size() > shown) {
			sb.append("... and ").append(lines.size() - shown).append(" more (View menu > Copy scan report for all)"); //$NON-NLS-1$ //$NON-NLS-2$
		}
		return sb.toString().trim();
	}

	/**
	 * Full plain-text scan report for bug reports: status, counts, timestamps, every package result, skipped package
	 * and error. Every line is scrubbed again; no credentials are ever part of the input.
	 */
	public static String fullReport(ScanReport report, ZoneId zone) {
		return fullReport(report, zone, null);
	}

	/** As {@link #fullReport(ScanReport, ZoneId)}, plus the "Type breakdown" of the given (current) index. */
	public static String fullReport(ScanReport report, ZoneId zone, org.brlog.fuzzyfind.index.ArtifactIndex index) {
		if (report == null) {
			return "No scan report available."; //$NON-NLS-1$
		}
		StringBuilder sb = new StringBuilder();
		sb.append("FuzzyFind scan report\n"); //$NON-NLS-1$
		line(sb, "Profile id: " + report.profileId()); //$NON-NLS-1$
		line(sb, "Status: " + report.status().name() + " (" + scanStatusText(report) + ")"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		line(sb, "Started: " + ArtifactFormat.formatTime(report.startedAt(), zone) + " " + zone); //$NON-NLS-1$ //$NON-NLS-2$
		line(sb, "Ended: " + ArtifactFormat.formatTime(report.endedAt(), zone) + " " + zone); //$NON-NLS-1$ //$NON-NLS-2$
		line(sb, "Duration: " + report.durationMillis() + " ms"); //$NON-NLS-1$ //$NON-NLS-2$
		line(sb, "Records read (folders included): " + report.totalArtifacts()); //$NON-NLS-1$
		line(sb, "Packages scanned: " + report.packageResults().size() + ", with problems: " //$NON-NLS-1$ //$NON-NLS-2$
				+ report.problemPackages());
		line(sb, "Packages skipped (disabled, previous artifacts kept): " + report.skippedPackages().size()); //$NON-NLS-1$
		line(sb, "Packages excluded (dropped from the index): " + report.excludedPackages().size()); //$NON-NLS-1$
		line(sb, "Errors: " + report.errors().size()); //$NON-NLS-1$
		if (index != null) {
			sb.append("\nType breakdown (items in the index):\n"); //$NON-NLS-1$
			for (String l : TypeBreakdown.of(index).lines()) {
				line(sb, "  " + l); //$NON-NLS-1$
			}
		}
		sb.append("\nPackage results:\n"); //$NON-NLS-1$
		for (PackageScanResult r : report.packageResults()) {
			line(sb, "  " + r.packageName() + ": " + r.status() + ", " + r.artifactCount() + " records, " //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
					+ r.durationMillis() + " ms" + (r.message().isEmpty() ? "" : " - " + r.message())); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
		}
		sb.append("\nSkipped packages:\n"); //$NON-NLS-1$
		for (String p : report.skippedPackages()) {
			line(sb, "  " + p); //$NON-NLS-1$
		}
		sb.append("\nExcluded packages:\n"); //$NON-NLS-1$
		for (String p : report.excludedPackages()) {
			line(sb, "  " + p); //$NON-NLS-1$
		}
		sb.append("\nErrors:\n"); //$NON-NLS-1$
		for (String e : report.errors()) {
			line(sb, "  " + e); //$NON-NLS-1$
		}
		return sb.toString();
	}

	private static void line(StringBuilder sb, String text) {
		sb.append(CredentialScrubber.scrub(text).replaceAll("[\\p{Cntrl}\\p{Cf}\\u2028\\u2029]", " ")).append('\n');
	}

	/** Progress text while a scan runs. */
	public static String progress(ScanProgress p) {
		StringBuilder sb = new StringBuilder("Scanning"); //$NON-NLS-1$
		if (!p.currentPackage().isEmpty()) {
			sb.append(' ').append(p.currentPackage());
		}
		if (p.packagesTotal() > 0) {
			sb.append(" (package ").append(Math.min(p.packagesDone() + 1, p.packagesTotal())).append(" of ") //$NON-NLS-1$ //$NON-NLS-2$
					.append(p.packagesTotal()).append(')');
		}
		sb.append(", ").append(p.artifactsFound()).append(" artifacts found"); //$NON-NLS-1$ //$NON-NLS-2$
		if (p.typesTotal() > 0) {
			sb.append(". Resolving types (").append(p.typesDone()).append('/').append(p.typesTotal()).append(')'); //$NON-NLS-1$
		}
		return sb.toString();
	}

	/** Results summary: "N results" / "showing first N of M". */
	public static String resultsSummary(int shown, int total, boolean cancelled) {
		if (cancelled) {
			return ""; //$NON-NLS-1$
		}
		if (total > shown) {
			return "Showing first " + shown + " of " + total + " matches"; //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		}
		return shown + (shown == 1 ? " result" : " results"); //$NON-NLS-1$ //$NON-NLS-2$
	}
}
