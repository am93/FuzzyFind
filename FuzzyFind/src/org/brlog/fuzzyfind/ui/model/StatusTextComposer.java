package org.brlog.fuzzyfind.ui.model;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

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

	/** One-line status. {@code report} is the last known scan (may be null); {@code artifactCount} -1 if no index. */
	public static String compose(Connection connection, ScanReport report, int artifactCount, ZoneId zone) {
		List<String> parts = new ArrayList<>();
		parts.add(connection.text());
		if (artifactCount < 0) {
			parts.add("No index"); //$NON-NLS-1$
		} else {
			parts.add(artifactCount + (artifactCount == 1 ? " artifact" : " artifacts")); //$NON-NLS-1$ //$NON-NLS-2$
		}
		if (report != null) {
			parts.add("Last scan " + ArtifactFormat.formatTime(report.endedAt(), zone)); //$NON-NLS-1$
			parts.add(scanStatusText(report));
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

	/** Tooltip: errors and failed packages of the last scan; empty when there is nothing to report. */
	public static String tooltip(ScanReport report, int maxLines) {
		if (report == null) {
			return ""; //$NON-NLS-1$
		}
		List<String> lines = new ArrayList<>();
		for (PackageScanResult r : report.packageResults()) {
			if (r.status() != ScanStatus.SUCCESS) {
				lines.add(r.packageName() + ": " + r.status() //$NON-NLS-1$
						+ (r.message().isEmpty() ? "" : " - " + r.message())); //$NON-NLS-1$ //$NON-NLS-2$
			}
		}
		lines.addAll(report.errors());
		if (lines.isEmpty()) {
			return ""; //$NON-NLS-1$
		}
		StringBuilder sb = new StringBuilder();
		int shown = Math.min(maxLines, lines.size());
		for (int i = 0; i < shown; i++) {
			sb.append(lines.get(i)).append('\n');
		}
		if (lines.size() > shown) {
			sb.append("... and ").append(lines.size() - shown).append(" more"); //$NON-NLS-1$ //$NON-NLS-2$
		}
		return sb.toString().trim();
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
