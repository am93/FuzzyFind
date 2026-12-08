package org.brlog.fuzzyfind.ui.open;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Maps an Integration Server package and qualified name ({@code ns.sub:name}) to the workspace locations where a
 * Designer-like tool MIGHT keep that element: a project named after the package (or any project that has a folder named
 * after the package), then one folder per namespace part, then a folder named after the element, which may contain
 * {@code node.ndf} or {@code flow.xml}. UNVERIFIED guess about the layout, never confirmed against a real Designer.
 * SWT-free and workspace-free.
 */
public final class WorkspacePaths {
	/** File names tried inside the element folder, in order of preference. */
	public static final List<String> ELEMENT_FILES = Collections.unmodifiableList(java.util.Arrays.asList("node.ndf", "flow.xml")); //$NON-NLS-1$ //$NON-NLS-2$

	/** One place to look. {@code project} null means: any project, with the package folder as first path segment. */
	public static final class Candidate {
		private final String project;
		private final List<String> path;
		private final boolean file;

		Candidate(String project, List<String> path, boolean file) {
			this.project = project;
			this.path = Collections.unmodifiableList(path);
			this.file = file;
		}

		/** Project name, or null for "any project". */
		public String project() {
			return project;
		}

		/** Path segments relative to the project root (including the package folder when {@link #project()} is null). */
		public List<String> path() {
			return path;
		}

		/** True if a file is expected at the path, false if a folder. */
		public boolean isFile() {
			return file;
		}

		@Override
		public String toString() {
			return (project == null ? "*" : project) + ":" + String.join("/", path) + (file ? "" : "/"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$ //$NON-NLS-5$
		}
	}

	private WorkspacePaths() {
	}

	/** Folder names below the package: the namespace parts, then the element name; empty if the name is unusable. */
	public static List<String> elementFolders(String qualifiedName) {
		List<String> out = new ArrayList<>();
		if (qualifiedName == null) {
			return out;
		}
		String q = qualifiedName.trim();
		int colon = q.indexOf(':');
		String ns = colon < 0 ? "" : q.substring(0, colon); //$NON-NLS-1$
		String name = colon < 0 ? q : q.substring(colon + 1);
		if (name.isEmpty()) {
			return new ArrayList<>();
		}
		if (!ns.isEmpty()) {
			for (String part : ns.split("\\.", -1)) { //$NON-NLS-1$
				if (part.isEmpty()) {
					return new ArrayList<>(); // "a..b" or ".." is not a namespace
				}
				out.add(part);
			}
		}
		out.add(name);
		for (String s : out) {
			if (!safeSegment(s)) {
				return new ArrayList<>();
			}
		}
		return out;
	}

	/** Rejects segments that could escape the project or are not valid file names. */
	static boolean safeSegment(String s) {
		return !s.isEmpty() && !s.equals(".") && !s.equals("..") && s.indexOf('/') < 0 && s.indexOf('\\') < 0 //$NON-NLS-1$ //$NON-NLS-2$
				&& s.indexOf('\0') < 0;
	}

	/**
	 * Candidates in order of preference: for node.ndf, flow.xml and then the element folder itself, first the project
	 * named like the package, then any project containing a folder named like the package.
	 */
	public static List<Candidate> candidates(String packageName, String qualifiedName) {
		List<Candidate> out = new ArrayList<>();
		List<String> folders = elementFolders(qualifiedName);
		if (folders.isEmpty() || packageName == null || !safeSegment(packageName.trim())) {
			return out;
		}
		String pkg = packageName.trim();
		for (String file : ELEMENT_FILES) {
			out.add(new Candidate(pkg, concat(null, folders, file), true));
			out.add(new Candidate(null, concat(pkg, folders, file), true));
		}
		out.add(new Candidate(pkg, concat(null, folders, null), false));
		out.add(new Candidate(null, concat(pkg, folders, null), false));
		return out;
	}

	private static List<String> concat(String first, List<String> folders, String last) {
		List<String> p = new ArrayList<>();
		if (first != null) {
			p.add(first);
		}
		p.addAll(folders);
		if (last != null) {
			p.add(last);
		}
		return p;
	}
}
