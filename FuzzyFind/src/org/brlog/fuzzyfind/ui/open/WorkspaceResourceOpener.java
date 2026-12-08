package org.brlog.fuzzyfind.ui.open;

import java.util.List;

import org.brlog.fuzzyfind.connector.CredentialScrubber;
import org.brlog.fuzzyfind.model.ArtifactRecord;

/**
 * Opens an element by finding the workspace resource a Designer-like tool might keep it in (see
 * {@link WorkspacePaths}; the layout is UNVERIFIED). Opens the first existing file with its default editor, otherwise
 * reveals the element folder in a navigator view. Without any matching resource it is not applicable (canOpen is
 * false) and reports "unsupported". The workspace is injected, so the decision logic is unit tested.
 */
public final class WorkspaceResourceOpener implements ArtifactOpener {
	public enum Kind {
		NONE, FILE, FOLDER
	}

	/** Access to the workspace; implemented in {@link WorkbenchWorkspaceAccess}. */
	public interface WorkspaceAccess {
		List<String> projectNames();

		/** Kind of the resource at {@code path} (segments below the project root) of an existing, open project. */
		Kind kind(String project, List<String> path);

		/** Opens the file with its default editor. */
		void openFile(String project, List<String> path) throws Exception; // NOSONAR

		/** Shows the folder/file in a navigator view and selects it. */
		void reveal(String project, List<String> path) throws Exception; // NOSONAR
	}

	/** A resource found for a record. */
	public static final class Found {
		public final String project;
		public final List<String> path;
		public final Kind kind;

		Found(String project, List<String> path, Kind kind) {
			this.project = project;
			this.path = path;
			this.kind = kind;
		}
	}

	private final WorkspaceAccess ws;

	public WorkspaceResourceOpener(WorkspaceAccess ws) {
		this.ws = ws;
	}

	/** @return the first existing candidate, or null */
	public Found find(ArtifactRecord record) {
		List<WorkspacePaths.Candidate> cands = WorkspacePaths.candidates(record.id().packageName(),
				record.id().qualifiedName());
		for (WorkspacePaths.Candidate c : cands) {
			if (c.project() != null) {
				Found f = probe(c.project(), c);
				if (f != null) {
					return f;
				}
			} else {
				for (String p : ws.projectNames()) {
					Found f = probe(p, c);
					if (f != null) {
						return f;
					}
				}
			}
		}
		return null;
	}

	private Found probe(String project, WorkspacePaths.Candidate c) {
		Kind k = ws.kind(project, c.path());
		if (k == Kind.NONE || (c.isFile() && k != Kind.FILE) || (!c.isFile() && k != Kind.FOLDER)) {
			return null;
		}
		return new Found(project, c.path(), k);
	}

	@Override
	public boolean canOpen(ArtifactRecord record) {
		return find(record) != null;
	}

	@Override
	public OpenResult open(ArtifactRecord record) {
		Found f = find(record);
		if (f == null) {
			return OpenResult.unsupported("No matching workspace resource found (expected a project or folder named after the package " //$NON-NLS-1$
					+ "'" + record.id().packageName() + "' with the element below it; this layout is an unverified guess)."); //$NON-NLS-1$ //$NON-NLS-2$
		}
		String where = f.project + "/" + String.join("/", f.path); //$NON-NLS-1$ //$NON-NLS-2$
		try {
			if (f.kind == Kind.FILE) {
				ws.openFile(f.project, f.path);
			} else {
				ws.reveal(f.project, f.path);
			}
			return OpenResult.opened();
		} catch (Exception e) {
			return OpenResult.unsupported("Found workspace resource " + where + " but could not " //$NON-NLS-1$ //$NON-NLS-2$
					+ (f.kind == Kind.FILE ? "open it" : "show it") + ": " + describe(e) + "."); //$NON-NLS-1$ //$NON-NLS-2$ //$NON-NLS-3$ //$NON-NLS-4$
		}
	}

	private static String describe(Throwable t) {
		String m = t.getMessage();
		String s = CredentialScrubber.scrub(t.getClass().getSimpleName() + (m == null || m.isEmpty() ? "" : ": " + m)); //$NON-NLS-1$ //$NON-NLS-2$
		return s.length() > 200 ? s.substring(0, 200) + "..." : s; //$NON-NLS-1$
	}
}
