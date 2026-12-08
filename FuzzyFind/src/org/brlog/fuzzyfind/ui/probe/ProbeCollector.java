package org.brlog.fuzzyfind.ui.probe;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;

import org.brlog.fuzzyfind.Activator;
import org.eclipse.core.commands.Command;
import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IFolder;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.ui.ide.IDE;
import org.eclipse.core.commands.common.NotDefinedException;
import org.eclipse.core.runtime.IConfigurationElement;
import org.eclipse.core.runtime.IContributor;
import org.eclipse.core.runtime.IExtension;
import org.eclipse.core.runtime.IExtensionPoint;
import org.eclipse.core.runtime.IExtensionRegistry;
import org.eclipse.core.runtime.IProduct;
import org.eclipse.core.runtime.Platform;
import org.eclipse.jface.bindings.Binding;
import org.eclipse.ui.IEditorDescriptor;
import org.eclipse.ui.IEditorRegistry;
import org.eclipse.ui.IFileEditorMapping;
import org.eclipse.ui.IWorkbench;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.commands.ICommandService;
import org.eclipse.ui.keys.IBindingService;
import org.eclipse.ui.views.IViewDescriptor;
import org.eclipse.ui.views.IViewRegistry;
import org.eclipse.ui.IPerspectiveDescriptor;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.Constants;

/** Reads the running workbench for {@link ProbeReport}. Every section is collected independently; failures are recorded. */
public final class ProbeCollector {
	private ProbeCollector() {
	}

	/** Must run on the UI thread with a running workbench. */
	public static ProbeData collect() {
		ProbeData d = new ProbeData();
		product(d);
		bundles(d);
		IWorkbench wb = PlatformUI.isWorkbenchRunning() ? PlatformUI.getWorkbench() : null;
		if (wb == null) {
			d.unavailable.put("Workbench", "not running"); //$NON-NLS-1$ //$NON-NLS-2$
			return d;
		}
		try {
			IViewRegistry vr = wb.getViewRegistry();
			for (IViewDescriptor v : vr.getViews()) {
				d.views.add(new ProbeData.Entry(v.getId(), v.getLabel(), "")); //$NON-NLS-1$
			}
		} catch (RuntimeException | LinkageError e) {
			fail(d, "Views", e); //$NON-NLS-1$
		}
		try {
			for (IPerspectiveDescriptor p : wb.getPerspectiveRegistry().getPerspectives()) {
				d.perspectives.add(new ProbeData.Entry(p.getId(), p.getLabel(), "")); //$NON-NLS-1$
			}
		} catch (RuntimeException | LinkageError e) {
			fail(d, "Perspectives", e); //$NON-NLS-1$
		}
		editors(d, wb.getEditorRegistry());
		commands(d, wb);
		extensionPoints(d);
		workspace(d, wb);
		return d;
	}

	private static void fail(ProbeData d, String section, Throwable e) {
		d.unavailable.put(section, e.getClass().getSimpleName());
		Activator.logWarning("Designer integration report: could not collect " + section, e); //$NON-NLS-1$
	}

	private static void product(ProbeData d) {
		try {
			IProduct p = Platform.getProduct();
			if (p != null) {
				d.productId = p.getId();
				d.productName = p.getName();
				d.applicationId = p.getApplication();
			}
			Bundle platform = Platform.getBundle("org.eclipse.platform"); //$NON-NLS-1$
			if (platform == null) {
				platform = Platform.getBundle("org.eclipse.core.runtime"); //$NON-NLS-1$
			}
			if (platform != null) {
				d.platformVersion = platform.getSymbolicName() + " " + platform.getVersion(); //$NON-NLS-1$
			}
			d.javaVersion = System.getProperty("java.version", ""); //$NON-NLS-1$ //$NON-NLS-2$
			d.os = Platform.getOS() + "/" + Platform.getOSArch(); //$NON-NLS-1$
		} catch (RuntimeException e) {
			fail(d, "Product", e); //$NON-NLS-1$
		}
	}

	private static void bundles(ProbeData d) {
		try {
			BundleContext ctx = Activator.getDefault().getBundle().getBundleContext();
			for (Bundle b : ctx.getBundles()) {
				String vendor = b.getHeaders().get(Constants.BUNDLE_VENDOR);
				String name = b.getHeaders().get(Constants.BUNDLE_NAME);
				d.bundles.add(new ProbeData.BundleInfo(b.getSymbolicName(), String.valueOf(b.getVersion()),
						state(b.getState()), vendor, name));
			}
		} catch (RuntimeException e) {
			fail(d, "Bundles", e); //$NON-NLS-1$
		}
	}

	static String state(int s) {
		switch (s) {
		case Bundle.UNINSTALLED:
			return "UNINSTALLED"; //$NON-NLS-1$
		case Bundle.INSTALLED:
			return "INSTALLED"; //$NON-NLS-1$
		case Bundle.RESOLVED:
			return "RESOLVED"; //$NON-NLS-1$
		case Bundle.STARTING:
			return "STARTING"; //$NON-NLS-1$
		case Bundle.STOPPING:
			return "STOPPING"; //$NON-NLS-1$
		case Bundle.ACTIVE:
			return "ACTIVE"; //$NON-NLS-1$
		default:
			return "state " + s; //$NON-NLS-1$
		}
	}

	private static void editors(ProbeData d, IEditorRegistry er) {
		try {
			for (IConfigurationElement e : Platform.getExtensionRegistry()
					.getConfigurationElementsFor("org.eclipse.ui.editors")) { //$NON-NLS-1$
				if ("editor".equals(e.getName()) && e.getAttribute("id") != null) { //$NON-NLS-1$ //$NON-NLS-2$
					d.editors.add(new ProbeData.Entry(e.getAttribute("id"), e.getAttribute("name"), //$NON-NLS-1$ //$NON-NLS-2$
							e.getAttribute("extensions"))); //$NON-NLS-1$
				}
			}
			// file extensions per editor id, for editors that are not stock Eclipse ones
			java.util.Map<String, Set<String>> ext = new java.util.LinkedHashMap<>();
			for (IFileEditorMapping m : er.getFileEditorMappings()) {
				for (IEditorDescriptor e : m.getEditors()) {
					String ex = (m.getName() == null || m.getName().equals("*") ? "" : m.getName()) + "." + m.getExtension(); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$
					ext.computeIfAbsent(e.getId(), k -> new LinkedHashSet<>()).add(ex);
				}
			}
			for (int i = 0; i < d.editors.size(); i++) {
				ProbeData.Entry e = d.editors.get(i);
				Set<String> x = ext.get(e.id);
				if (x != null) {
					d.editors.set(i, new ProbeData.Entry(e.id, e.b, String.join(",", x))); //$NON-NLS-1$
				}
			}
			// editors known only through file mappings (e.g. registered for an extension, not listed above)
			Set<String> known = new HashSet<>();
			for (ProbeData.Entry e : d.editors) {
				known.add(e.id);
			}
			for (java.util.Map.Entry<String, Set<String>> x : ext.entrySet()) {
				if (known.add(x.getKey())) {
					d.editors.add(new ProbeData.Entry(x.getKey(), "", String.join(",", x.getValue()))); //$NON-NLS-1$ //$NON-NLS-2$
				}
			}
		} catch (RuntimeException | LinkageError e) {
			fail(d, "Editors", e); //$NON-NLS-1$
		}
	}

	private static void commands(ProbeData d, IWorkbench wb) {
		try {
			ICommandService cs = wb.getService(ICommandService.class);
			for (Object o : cs.getDefinedCommandIds()) {
				String id = String.valueOf(o);
				Command c = cs.getCommand(id);
				String name = ""; //$NON-NLS-1$
				String cat = ""; //$NON-NLS-1$
				try {
					name = c.getName();
					cat = c.getCategory().getId() + " / " + c.getCategory().getName(); //$NON-NLS-1$
				} catch (NotDefinedException e) {
					// a command can be defined without a name or category; keep what we have
				}
				d.commands.add(new ProbeData.Entry(id, name, cat));
			}
		} catch (RuntimeException | LinkageError e) {
			fail(d, "Commands", e); //$NON-NLS-1$
		}
		try {
			IBindingService bs = wb.getService(IBindingService.class);
			for (Binding b : bs.getBindings()) {
				if (b.getParameterizedCommand() != null) {
					d.bindings.add(new ProbeData.Entry(b.getParameterizedCommand().getId(), b.getTriggerSequence().format(),
							b.getContextId()));
				}
			}
		} catch (RuntimeException | LinkageError e) {
			fail(d, "Key bindings", e); //$NON-NLS-1$
		}
	}

	private static void extensionPoints(ProbeData d) {
		try {
			Set<String> vendor = new HashSet<>();
			for (ProbeData.BundleInfo b : d.bundles) {
				if (ProbeFilter.isVendorBundle(b.symbolicName, b.vendor, b.name)) {
					vendor.add(b.symbolicName);
				}
			}
			IExtensionRegistry reg = Platform.getExtensionRegistry();
			for (IExtensionPoint p : reg.getExtensionPoints()) {
				IContributor c = p.getContributor();
				if (c != null && vendor.contains(c.getName())) {
					d.definedExtensionPoints.add(new ProbeData.Entry(p.getUniqueIdentifier(), c.getName(), "")); //$NON-NLS-1$
				}
			}
			for (String bundle : vendor) {
				Set<String> seen = new HashSet<>();
				for (IExtension x : reg.getExtensions(bundle)) {
					if (seen.add(x.getExtensionPointUniqueIdentifier())) {
						d.extendedExtensionPoints.add(new ProbeData.Entry(x.getExtensionPointUniqueIdentifier(), bundle, "")); //$NON-NLS-1$
					}
				}
			}
		} catch (RuntimeException | LinkageError e) {
			fail(d, "Extension points", e); //$NON-NLS-1$
		}
	}

	private static final int MAX_PROJECTS = 60;
	private static final int SAMPLE_FOLDERS = 3;
	private static final int MAX_LISTING_LINES = 40;

	/** Project names, natures and a small names-only sample of the folder layout, with the default editor per file. */
	private static void workspace(ProbeData d, IWorkbench wb) {
		try {
			int n = 0;
			for (IProject p : ResourcesPlugin.getWorkspace().getRoot().getProjects()) {
				if (n++ >= MAX_PROJECTS) {
					break;
				}
				String natures = ""; //$NON-NLS-1$
				if (p.isOpen()) {
					natures = String.join(",", p.getDescription().getNatureIds()); //$NON-NLS-1$
				}
				d.workspaceProjects.add(new ProbeData.Entry(p.getName(), p.isOpen() ? "open" : "closed", natures)); //$NON-NLS-1$ //$NON-NLS-2$
				if (p.isOpen()) {
					sample(d, p);
				}
			}
		} catch (CoreException | RuntimeException | LinkageError e) {
			fail(d, "Workspace", e); //$NON-NLS-1$
		}
	}

	private static void sample(ProbeData d, IProject p) throws CoreException {
		int folders = 0;
		for (IResource top : p.members()) {
			if (!(top instanceof IFolder) || top.getName().startsWith(".")) { //$NON-NLS-1$
				continue;
			}
			if (folders++ >= SAMPLE_FOLDERS) {
				break;
			}
			int[] lines = { 0 };
			list(d, p.getName(), (IFolder) top, top.getName(), 2, lines);
		}
	}

	private static void list(ProbeData d, String project, IFolder f, String rel, int depth, int[] lines)
			throws CoreException {
		d.workspaceLayout.add(new ProbeData.Entry(project, rel + "/", "")); //$NON-NLS-1$ //$NON-NLS-2$
		if (depth == 0) {
			return;
		}
		for (IResource m : f.members()) {
			if (lines[0]++ >= MAX_LISTING_LINES) {
				return;
			}
			String r = rel + "/" + m.getName(); //$NON-NLS-1$
			if (m instanceof IFolder) {
				list(d, project, (IFolder) m, r, depth - 1, lines);
			} else if (m instanceof IFile) {
				String editor = ""; //$NON-NLS-1$
				try {
					IEditorDescriptor ed = IDE.getDefaultEditor((IFile) m);
					editor = ed == null ? "(none)" : ed.getId(); //$NON-NLS-1$
				} catch (RuntimeException e) {
					editor = "(error)"; //$NON-NLS-1$
				}
				d.workspaceLayout.add(new ProbeData.Entry(project, r, editor));
			}
		}
	}
}
