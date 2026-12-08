package org.brlog.fuzzyfind.ui.probe;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Plain data collected from a running workbench by {@link ProbeCollector}; formatted by {@link ProbeReport}. SWT-free. */
public final class ProbeData {
	/** An installed bundle. */
	public static final class BundleInfo {
		public final String symbolicName;
		public final String version;
		public final String state;
		public final String vendor;
		public final String name;

		public BundleInfo(String symbolicName, String version, String state, String vendor, String name) {
			this.symbolicName = nz(symbolicName);
			this.version = nz(version);
			this.state = nz(state);
			this.vendor = nz(vendor);
			this.name = nz(name);
		}
	}

	/** A generic registry entry; meaning of {@code b} and {@code c} depends on the list (see field docs). */
	public static final class Entry {
		public final String id;
		public final String b;
		public final String c;

		public Entry(String id, String b, String c) {
			this.id = nz(id);
			this.b = nz(b);
			this.c = nz(c);
		}
	}

	public String productId = ""; //$NON-NLS-1$
	public String productName = ""; //$NON-NLS-1$
	public String applicationId = ""; //$NON-NLS-1$
	public String platformVersion = ""; //$NON-NLS-1$
	public String javaVersion = ""; //$NON-NLS-1$
	public String os = ""; //$NON-NLS-1$

	/** All installed bundles; the report keeps only those matching {@link ProbeFilter#isVendorBundle}. */
	public final List<BundleInfo> bundles = new ArrayList<>();
	/** id, label, "" */
	public final List<Entry> views = new ArrayList<>();
	/** id, label, "" */
	public final List<Entry> perspectives = new ArrayList<>();
	/** id, label, comma separated file extensions the editor is registered for */
	public final List<Entry> editors = new ArrayList<>();
	/** All defined commands: id, name, category (category id and name). Filtered by the report. */
	public final List<Entry> commands = new ArrayList<>();
	/** id of the command, key sequence, context id. Filtered by the report to the selected commands. */
	public final List<Entry> bindings = new ArrayList<>();
	/** Extension points DEFINED by vendor bundles: id, contributing bundle, "". */
	public final List<Entry> definedExtensionPoints = new ArrayList<>();
	/** Extension point ids EXTENDED by vendor bundles: id, contributing bundle, "". */
	public final List<Entry> extendedExtensionPoints = new ArrayList<>();
	/** Workspace projects: name, "open"/"closed", comma separated nature ids. */
	public final List<Entry> workspaceProjects = new ArrayList<>();
	/** Names-only layout sample: project, path relative to the project ("dir/" for folders), default editor id of files. */
	public final List<Entry> workspaceLayout = new ArrayList<>();
	/** Section title to the reason it could not be collected. */
	public final Map<String, String> unavailable = new LinkedHashMap<>();

	private static String nz(String s) {
		return s == null ? "" : s; //$NON-NLS-1$
	}
}
