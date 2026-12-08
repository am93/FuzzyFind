package org.brlog.fuzzyfind.ui.model;

import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.ArtifactType;
import org.brlog.fuzzyfind.search.SearchFilter;

/**
 * Folders are not items: flow services, adapters, documents etc. are. The index may still contain folder records;
 * the UI never shows, counts or offers them.
 */
public final class ItemFilter {
	/** Stable filter id. */
	public static final String ID = "excludeFolders"; //$NON-NLS-1$

	private static final SearchFilter EXCLUDE_FOLDERS = new SearchFilter() {
		@Override
		public String id() {
			return ID;
		}

		@Override
		public boolean accepts(ArtifactRecord record) {
			return isItem(record);
		}
	};

	private ItemFilter() {
	}

	public static boolean isItem(ArtifactRecord r) {
		return isItemType(r.type());
	}

	public static boolean isItemType(ArtifactType t) {
		return !ArtifactType.FOLDER.equals(t);
	}

	/** Filter to add to every query the view builds. */
	public static SearchFilter excludeFolders() {
		return EXCLUDE_FOLDERS;
	}
}
