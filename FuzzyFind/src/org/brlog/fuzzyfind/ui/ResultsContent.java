package org.brlog.fuzzyfind.ui;

import java.util.List;

import org.brlog.fuzzyfind.search.ScoredArtifact;
import org.eclipse.jface.viewers.ILazyContentProvider;
import org.eclipse.jface.viewers.TableViewer;
import org.eclipse.jface.viewers.Viewer;

/** Virtual-table content: the input is a {@code ScoredArtifact[]}; rows are materialised on demand. */
final class ResultsContent implements ILazyContentProvider {
	private TableViewer viewer;
	private ScoredArtifact[] items = new ScoredArtifact[0];

	@Override
	public void inputChanged(Viewer v, Object oldInput, Object newInput) {
		this.viewer = (TableViewer) v;
		this.items = newInput instanceof ScoredArtifact[] ? (ScoredArtifact[]) newInput : new ScoredArtifact[0];
	}

	@Override
	public void updateElement(int index) {
		if (viewer != null && index >= 0 && index < items.length) {
			viewer.replace(items[index], index);
		}
	}

	static ScoredArtifact[] toArray(List<ScoredArtifact> l) {
		return l.toArray(new ScoredArtifact[0]);
	}
}
