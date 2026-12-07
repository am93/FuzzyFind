package org.brlog.fuzzyfind.search;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

import org.brlog.fuzzyfind.model.ArtifactRecord;
import org.brlog.fuzzyfind.model.ArtifactType;

/** Immutable search request: free text plus AND-ed {@link SearchFilter}s and a result limit. */
public final class SearchQuery {
	public static final int DEFAULT_LIMIT = 200;

	private final String text;
	private final List<SearchFilter> filters;
	private final int limit;

	private SearchQuery(Builder b) {
		this.text = b.text == null ? "" : b.text.trim();
		this.filters = Collections.unmodifiableList(new ArrayList<>(b.filters));
		this.limit = b.limit > 0 ? b.limit : DEFAULT_LIMIT;
	}

	public static Builder builder() {
		return new Builder();
	}

	/** Shortcut: text only, no filters, default limit. */
	public static SearchQuery of(String text) {
		return builder().text(text).build();
	}

	/** Trimmed query text; empty means "match everything allowed by the filters". */
	public String text() {
		return text;
	}

	public List<SearchFilter> filters() {
		return filters;
	}

	public int limit() {
		return limit;
	}

	/** True if every filter accepts the record. */
	public boolean acceptsRecord(ArtifactRecord r) {
		for (SearchFilter f : filters) {
			if (!f.accepts(r)) {
				return false;
			}
		}
		return true;
	}

	/** False if some filter excludes the whole profile. */
	public boolean acceptsProfile(String profileId) {
		for (SearchFilter f : filters) {
			if (!f.appliesToProfile(profileId)) {
				return false;
			}
		}
		return true;
	}

	@Override
	public String toString() {
		return "SearchQuery[\"" + text + "\", filters=" + filters.size() + ", limit=" + limit + "]";
	}

	public static final class Builder {
		private String text = "";
		private final List<SearchFilter> filters = new ArrayList<>();
		private int limit = DEFAULT_LIMIT;

		private Builder() {
		}

		public Builder text(String v) {
			this.text = v;
			return this;
		}

		public Builder limit(int v) {
			this.limit = v;
			return this;
		}

		/** Adds any filter (extension point). */
		public Builder filter(SearchFilter f) {
			this.filters.add(java.util.Objects.requireNonNull(f, "filter"));
			return this;
		}

		public Builder types(Collection<ArtifactType> types) {
			return types == null || types.isEmpty() ? this : filter(SearchFilters.types(types));
		}

		public Builder packages(Collection<String> names) {
			return names == null || names.isEmpty() ? this : filter(SearchFilters.packages(names));
		}

		public Builder namespacePrefix(String prefix) {
			return prefix == null || prefix.isBlank() ? this : filter(SearchFilters.namespacePrefix(prefix));
		}

		public Builder profileId(String profileId) {
			return profileId == null || profileId.isBlank() ? this : filter(SearchFilters.profile(profileId));
		}

		public SearchQuery build() {
			return new SearchQuery(this);
		}
	}
}
