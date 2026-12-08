package org.brlog.fuzzyfind.ui.probe;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.brlog.fuzzyfind.connector.CredentialScrubber;

/**
 * Formats {@link ProbeData} as the plain text "Designer integration report" the user copies and sends back. Applies the
 * {@link ProbeFilter}s, caps list sizes and scrubs credentials and user paths. SWT-free.
 */
public final class ProbeReport {
	/** Maximum lines of one section; the rest is summarised as a count. */
	public static final int MAX_LINES = 3000;

	private static final Pattern UNIX_HOME = Pattern.compile("(/Users|/home)/[^/\\s:;\"']+"); //$NON-NLS-1$
	private static final Pattern WIN_HOME = Pattern.compile("(?i)[a-z]:[\\\\/]+Users[\\\\/]+[^\\\\/\\s:;\"']+"); //$NON-NLS-1$

	private ProbeReport() {
	}

	/** @param userHome value of {@code user.home} (may be null) and {@code userName} are removed from the text if present */
	public static String format(ProbeData d, String userHome, String userName) {
		String nl = "\n"; //$NON-NLS-1$
		StringBuilder sb = new StringBuilder();
		sb.append("FuzzyFind Designer integration report").append(nl); //$NON-NLS-1$
		sb.append("Status: raw facts from this workbench; nothing here was interpreted or verified.").append(nl); //$NON-NLS-1$
		sb.append("Please run this inside webMethods Designer and paste the whole text back.").append(nl).append(nl); //$NON-NLS-1$

		section(sb, "Product"); //$NON-NLS-1$
		sb.append("product id: ").append(d.productId).append(nl); //$NON-NLS-1$
		sb.append("product name: ").append(d.productName).append(nl); //$NON-NLS-1$
		sb.append("application id: ").append(d.applicationId).append(nl); //$NON-NLS-1$
		sb.append("platform version: ").append(d.platformVersion).append(nl); //$NON-NLS-1$
		sb.append("java version: ").append(d.javaVersion).append(nl); //$NON-NLS-1$
		sb.append("os: ").append(d.os).append(nl).append(nl); //$NON-NLS-1$

		List<ProbeData.BundleInfo> vendor = new ArrayList<>();
		for (ProbeData.BundleInfo b : d.bundles) {
			if (ProbeFilter.isVendorBundle(b.symbolicName, b.vendor, b.name)) {
				vendor.add(b);
			}
		}
		vendor.sort(Comparator.comparing((ProbeData.BundleInfo b) -> b.symbolicName));
		section(sb, "Bundles suggesting webMethods / Software AG / IBM / wm (" + vendor.size() + " of " + d.bundles.size() + " installed)"); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		sb.append("format: symbolic-name | version | state | vendor | name").append(nl); //$NON-NLS-1$
		lines(sb, vendor, b -> b.symbolicName + " | " + b.version + " | " + b.state + " | " + b.vendor + " | " + b.name); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$

		entries(sb, d, "Views", "format: id | label", d.views, e -> e.id + " | " + e.b); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		entries(sb, d, "Perspectives", "format: id | label", d.perspectives, e -> e.id + " | " + e.b); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
		entries(sb, d, "Editors", "format: id | label | file extensions", d.editors, //$NON-NLS-1$ //$NON-NLS-2$
				e -> e.id + " | " + e.b + " | " + e.c); //$NON-NLS-1$ //$NON-NLS-2$

		List<ProbeData.Entry> cmds = new ArrayList<>();
		Set<String> cmdIds = new HashSet<>();
		for (ProbeData.Entry c : d.commands) {
			if (ProbeFilter.isInterestingCommand(c.id, c.b, c.c)) {
				cmds.add(c);
				cmdIds.add(c.id);
			}
		}
		entries(sb, d, "Commands matching open/go/navigate/find/element/node/service/package/integration/wm/softwareag (" //$NON-NLS-1$
				+ cmds.size() + " of " + d.commands.size() + " defined)", "format: id | name | category", cmds, //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
				e -> e.id + " | " + e.b + " | " + e.c); //$NON-NLS-1$ //$NON-NLS-2$
		List<ProbeData.Entry> keys = new ArrayList<>();
		for (ProbeData.Entry k : d.bindings) {
			if (cmdIds.contains(k.id)) {
				keys.add(k);
			}
		}
		entries(sb, d, "Key bindings of those commands", "format: command id | keys | context id", keys, //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
				e -> e.id + " | " + e.b + " | " + e.c); //$NON-NLS-1$ //$NON-NLS-2$
		entries(sb, d, "Extension points defined by those bundles", "format: extension point id | bundle", //$NON-NLS-1$ //$NON-NLS-2$
				d.definedExtensionPoints, e -> e.id + " | " + e.b); //$NON-NLS-1$
		entries(sb, d, "Extension points extended by those bundles", "format: extension point id | bundle", //$NON-NLS-1$ //$NON-NLS-2$
				d.extendedExtensionPoints, e -> e.id + " | " + e.b); //$NON-NLS-1$
		entries(sb, d, "Workspace projects (names and natures only)", "format: project | state | nature ids", //$NON-NLS-1$ //$NON-NLS-2$
				d.workspaceProjects, e -> e.id + " | " + e.b + " | " + e.c); //$NON-NLS-1$ //$NON-NLS-2$
		section(sb, "Workspace layout sample (up to 3 folders per project, 2 levels, file names only)"); //$NON-NLS-1$
		sb.append("format: project | path | default editor id of the file\n"); //$NON-NLS-1$
		lines(sb, d.workspaceLayout, e -> e.id + " | " + e.b + (e.c.isEmpty() ? "" : " | " + e.c)); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
		unavailable(sb, d);
		return scrub(sb.toString(), userHome, userName);
	}

	/** Credential scrubbing plus removal of user home paths and the user name. */
	static String scrub(String text, String userHome, String userName) {
		String s = CredentialScrubber.scrub(text);
		if (userHome != null && userHome.length() >= 3) {
			s = s.replace(userHome, "<home>"); //$NON-NLS-1$
		}
		s = UNIX_HOME.matcher(s).replaceAll("$1/<user>"); //$NON-NLS-1$
		s = WIN_HOME.matcher(s).replaceAll("<home>"); //$NON-NLS-1$
		if (userName != null && userName.length() >= 3) {
			s = s.replace(userName, "<user>"); //$NON-NLS-1$
		}
		return s;
	}

	private static void section(StringBuilder sb, String title) {
		sb.append("== ").append(title).append(" ==\n"); //$NON-NLS-1$ //$NON-NLS-2$
	}

	private static <T> void lines(StringBuilder sb, List<T> items, java.util.function.Function<T, String> f) {
		int n = 0;
		for (T t : items) {
			if (n++ >= MAX_LINES) {
				sb.append("... ").append(items.size() - MAX_LINES).append(" more not shown\n"); //$NON-NLS-1$ //$NON-NLS-2$
				break;
			}
			sb.append(f.apply(t)).append('\n');
		}
		if (items.isEmpty()) {
			sb.append("(none)\n"); //$NON-NLS-1$
		}
		sb.append('\n');
	}

	private static void entries(StringBuilder sb, ProbeData d, String title, String format, List<ProbeData.Entry> items,
			java.util.function.Function<ProbeData.Entry, String> f) {
		section(sb, title);
		sb.append(format).append('\n');
		List<ProbeData.Entry> sorted = new ArrayList<>(items);
		sorted.sort(Comparator.comparing((ProbeData.Entry e) -> e.id).thenComparing(e -> e.b));
		lines(sb, sorted, f);
	}

	private static void unavailable(StringBuilder sb, ProbeData d) {
		if (d.unavailable.isEmpty()) {
			return;
		}
		section(sb, "Sections that could not be collected"); //$NON-NLS-1$
		for (Map.Entry<String, String> u : d.unavailable.entrySet()) {
			sb.append(u.getKey()).append(": ").append(u.getValue()).append('\n'); //$NON-NLS-1$
		}
		sb.append('\n');
	}
}
