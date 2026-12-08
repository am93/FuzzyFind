package org.brlog.fuzzyfind.ui;

import java.util.ArrayList;
import java.util.List;

import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.search.MatchField;
import org.brlog.fuzzyfind.search.ScoredArtifact;
import org.brlog.fuzzyfind.ui.model.ArtifactFormat;
import org.brlog.fuzzyfind.ui.model.HighlightRanges;
import org.brlog.fuzzyfind.ui.model.ResultColumn;
import org.eclipse.jface.viewers.StyledCellLabelProvider;
import org.eclipse.jface.viewers.ViewerCell;
import org.eclipse.swt.SWT;
import org.eclipse.swt.custom.StyleRange;

/** Cell content per column; match ranges are drawn bold (via the SWT-free {@link HighlightRanges}). */
final class ResultLabelProvider extends StyledCellLabelProvider {
	private final ResultColumn column;
	private volatile boolean highlight;

	ResultLabelProvider(ResultColumn column, boolean highlight) {
		this.column = column;
		this.highlight = highlight;
	}

	void setHighlight(boolean on) {
		this.highlight = on;
	}

	@Override
	public void update(ViewerCell cell) {
		ScoredArtifact s = (ScoredArtifact) cell.getElement();
		ArtifactRecord r = s.record();
		String text;
		List<int[]> ranges = List.of();
		switch (column) {
		case NAME:
			text = r.displayName();
			if (highlight) {
				ranges = HighlightRanges.forName(s.matchRanges(), r.id().qualifiedName(), text);
			}
			break;
		case TYPE:
			text = ArtifactFormat.typeLabel(r);
			cell.setImage(Images.forType(r.type()));
			break;
		case PACKAGE:
			text = r.id().packageName();
			if (highlight) {
				ranges = HighlightRanges.forField(s.matchRanges(), MatchField.PACKAGE, text.length(), 0);
			}
			break;
		case PATH:
			text = ArtifactFormat.pathCell(r);
			if (highlight) {
				ranges = HighlightRanges.forPath(s.matchRanges(), r.id().qualifiedName(),
						ArtifactFormat.namespaceOf(r), text);
			}
			break;
		case DESCRIPTION:
		default:
			text = ArtifactFormat.oneLine(r.description());
			if (highlight && text.equals(r.description())) {
				ranges = HighlightRanges.forField(s.matchRanges(), MatchField.DESCRIPTION, text.length(), 0);
			}
			break;
		}
		cell.setText(text);
		List<StyleRange> styles = new ArrayList<>();
		for (int[] rg : ranges) {
			StyleRange sr = new StyleRange();
			sr.start = rg[0];
			sr.length = rg[1];
			sr.fontStyle = SWT.BOLD;
			styles.add(sr);
		}
		cell.setStyleRanges(styles.isEmpty() ? null : styles.toArray(new StyleRange[0]));
		super.update(cell);
	}

	@Override
	public String getToolTipText(Object element) {
		ScoredArtifact s = (ScoredArtifact) element;
		return ArtifactFormat.tooltip(s.record());
	}
}
