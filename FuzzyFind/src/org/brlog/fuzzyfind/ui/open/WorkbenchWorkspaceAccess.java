package org.brlog.fuzzyfind.ui.open;

import java.util.ArrayList;
import java.util.List;

import org.eclipse.core.resources.IContainer;
import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.IPath;
import org.eclipse.core.runtime.Path;
import org.eclipse.jface.viewers.StructuredSelection;
import org.eclipse.ui.IViewPart;
import org.eclipse.ui.IWorkbenchPage;
import org.eclipse.ui.IWorkbenchWindow;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.ide.IDE;
import org.eclipse.ui.part.ISetSelectionTarget;

/** Eclipse workspace and workbench wiring for {@link WorkspaceResourceOpener}. */
public final class WorkbenchWorkspaceAccess implements WorkspaceResourceOpener.WorkspaceAccess {
	private static final String PROJECT_EXPLORER = "org.eclipse.ui.navigator.ProjectExplorer"; //$NON-NLS-1$

	public static WorkspaceResourceOpener createOpener() {
		return new WorkspaceResourceOpener(new WorkbenchWorkspaceAccess());
	}

	@Override
	public List<String> projectNames() {
		List<String> out = new ArrayList<>();
		for (IProject p : ResourcesPlugin.getWorkspace().getRoot().getProjects()) {
			if (p.isOpen()) {
				out.add(p.getName());
			}
		}
		return out;
	}

	private static IResource find(String project, List<String> path) {
		IProject p = ResourcesPlugin.getWorkspace().getRoot().getProject(project);
		if (!p.exists() || !p.isOpen()) {
			return null;
		}
		IPath rel = Path.EMPTY;
		for (String s : path) {
			rel = rel.append(s);
		}
		return rel.isEmpty() ? p : p.findMember(rel);
	}

	@Override
	public WorkspaceResourceOpener.Kind kind(String project, List<String> path) {
		IResource r = find(project, path);
		if (r instanceof IFile) {
			return WorkspaceResourceOpener.Kind.FILE;
		}
		return r instanceof IContainer ? WorkspaceResourceOpener.Kind.FOLDER : WorkspaceResourceOpener.Kind.NONE;
	}

	private static IWorkbenchPage page() {
		IWorkbenchWindow w = PlatformUI.getWorkbench().getActiveWorkbenchWindow();
		IWorkbenchPage p = w == null ? null : w.getActivePage();
		if (p == null) {
			throw new IllegalStateException("no active workbench page"); //$NON-NLS-1$
		}
		return p;
	}

	@Override
	public void openFile(String project, List<String> path) throws Exception { // NOSONAR
		IResource r = find(project, path);
		if (!(r instanceof IFile)) {
			throw new IllegalStateException("resource disappeared"); //$NON-NLS-1$
		}
		IDE.openEditor(page(), (IFile) r, true); // default editor of the file
	}

	@Override
	public void reveal(String project, List<String> path) throws Exception { // NOSONAR
		IResource r = find(project, path);
		if (r == null) {
			throw new IllegalStateException("resource disappeared"); //$NON-NLS-1$
		}
		IViewPart v = page().showView(PROJECT_EXPLORER);
		if (!(v instanceof ISetSelectionTarget)) {
			throw new IllegalStateException("Project Explorer cannot reveal resources"); //$NON-NLS-1$
		}
		((ISetSelectionTarget) v).selectReveal(new StructuredSelection(r));
	}
}
