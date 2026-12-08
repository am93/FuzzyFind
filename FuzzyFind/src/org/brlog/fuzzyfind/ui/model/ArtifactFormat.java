package org.brlog.fuzzyfind.ui.model;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.brlog.fuzzyfind.model.ArtifactRecord;

/** Text formatting of artifacts for copy actions and the details dialog. */
public final class ArtifactFormat {
	private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"); //$NON-NLS-1$

	private ArtifactFormat() {
	}

	/** Fully qualified name, e.g. {@code my.ns:myService}. */
	public static String qualifiedName(ArtifactRecord r) {
		return r.id().qualifiedName();
	}

	/**
	 * Folder path of the item inside its package with '/' separators ({@code a.b.c:svc} gives {@code a/b/c});
	 * empty for an item at the package root. Never contains the item name.
	 */
	public static String relativePath(ArtifactRecord r) {
		String ns = namespaceOf(r);
		return ns.replace('.', '/');
	}

	/** Dotted namespace of the item: the record's namespace, else its parent folder, else the part before ':'. */
	public static String namespaceOf(ArtifactRecord r) {
		if (!r.namespace().isEmpty()) {
			return r.namespace();
		}
		if (!r.parentFolder().isEmpty()) {
			return r.parentFolder();
		}
		String qn = r.id().qualifiedName();
		int colon = qn.indexOf(':');
		return colon > 0 ? qn.substring(0, colon) : "";
	}

	/** Text of the Path column: the relative path, or {@code /} for items at the package root. */
	public static String pathCell(ArtifactRecord r) {
		String p = relativePath(r);
		return p.isEmpty() ? "/" : p; //$NON-NLS-1$
	}

	/** {@code relative/path/name}; just the name for an item at the package root. */
	public static String copyPath(ArtifactRecord r) {
		String p = relativePath(r);
		return p.isEmpty() ? r.displayName() : p + "/" + r.displayName(); //$NON-NLS-1$
	}

	/** Multi-line tooltip of a result row. */
	public static String tooltip(ArtifactRecord r) {
		return "Package: " + r.id().packageName() + "\nType: " + typeLabel(r) + "\nPath: " + copyPath(r) //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
				+ "\nQualified name: " + qualifiedName(r); //$NON-NLS-1$
	}

	public static String typeLabel(ArtifactRecord r) {
		return r.type().displayName();
	}

	/** Single line description for table cells (newlines collapsed). */
	public static String oneLine(String s) {
		return s == null ? "" : s.replaceAll("\\s+", " ").trim(); //$NON-NLS-1$ //$NON-NLS-2$
	}

	public static String formatTime(Instant t, ZoneId zone) {
		return t == null ? "" : TS.format(t.atZone(zone)); //$NON-NLS-1$
	}

	/** Label/value lines with all indexed metadata. */
	public static List<String[]> details(ArtifactRecord r, ZoneId zone) {
		List<String[]> l = new ArrayList<>();
		l.add(new String[] { "Package", r.id().packageName() }); //$NON-NLS-1$
		l.add(new String[] { "Type", r.type().displayName() + " (" + r.type().id() + ")" }); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		l.add(new String[] { "Name", r.displayName() }); //$NON-NLS-1$
		l.add(new String[] { "Path", pathCell(r) }); //$NON-NLS-1$
		l.add(new String[] { "Qualified name", r.id().qualifiedName() }); //$NON-NLS-1$
		l.add(new String[] { "Namespace", r.namespace() }); //$NON-NLS-1$
		l.add(new String[] { "Parent folder", r.parentFolder() }); //$NON-NLS-1$
		l.add(new String[] { "Description", r.description() }); //$NON-NLS-1$
		l.add(new String[] { "Last modified", //$NON-NLS-1$
				r.lastModified() == null ? "" : formatTime(Instant.ofEpochMilli(r.lastModified()), zone) }); //$NON-NLS-1$
		for (Map.Entry<String, String> e : r.extra().entrySet()) {
			l.add(new String[] { e.getKey(), e.getValue() });
		}
		return l;
	}

	/** The same lines as plain text ("label: value"). */
	public static String detailsText(ArtifactRecord r, ZoneId zone) {
		StringBuilder sb = new StringBuilder();
		for (String[] kv : details(r, zone)) {
			sb.append(kv[0]).append(": ").append(kv[1]).append('\n'); //$NON-NLS-1$
		}
		return sb.toString();
	}
}
