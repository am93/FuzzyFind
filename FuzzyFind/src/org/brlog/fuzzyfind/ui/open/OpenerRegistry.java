package org.brlog.fuzzyfind.ui.open;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.brlog.fuzzyfind.model.ArtifactRecord;

/**
 * Chooses among contributed openers. An opener restricted to artifact type ids (the extension's {@code types}
 * attribute, comma separated; empty or {@code *} = all types) is only asked for records of those types. First
 * contribution that can open the record wins; with none, {@link NoopOpener} reports "unsupported". SWT-free.
 */
public final class OpenerRegistry implements ArtifactOpener {
	private static final class Entry {
		final Set<String> types;
		final ArtifactOpener opener;

		Entry(Set<String> types, ArtifactOpener opener) {
			this.types = types;
			this.opener = opener;
		}

		boolean applies(ArtifactRecord r) {
			return types.isEmpty() || types.contains(r.type().id());
		}
	}

	private final List<Entry> entries = new ArrayList<>();
	private final ArtifactOpener fallback;

	public OpenerRegistry() {
		this(new NoopOpener());
	}

	public OpenerRegistry(ArtifactOpener fallback) {
		this.fallback = fallback;
	}

	/** @param typesAttribute value of the {@code types} attribute, may be null */
	public void add(String typesAttribute, ArtifactOpener opener) {
		entries.add(new Entry(parseTypes(typesAttribute), opener));
	}

	public int size() {
		return entries.size();
	}

	static Set<String> parseTypes(String attr) {
		Set<String> s = new HashSet<>();
		if (attr != null) {
			for (String t : attr.split(",")) {
				String x = t.trim();
				if (!x.isEmpty() && !x.equals("*")) {
					s.add(x);
				} else if (x.equals("*")) {
					return Collections.emptySet();
				}
			}
		}
		return s;
	}

	private ArtifactOpener pick(ArtifactRecord r) {
		for (Entry e : entries) {
			try {
				if (e.applies(r) && e.opener.canOpen(r)) {
					return e.opener;
				}
			} catch (RuntimeException ex) {
				// a faulty contribution must not break the view
			}
		}
		return null;
	}

	@Override
	public boolean canOpen(ArtifactRecord record) {
		return pick(record) != null;
	}

	@Override
	public OpenResult open(ArtifactRecord record) {
		ArtifactOpener o = pick(record);
		if (o == null) {
			return fallback.open(record);
		}
		try {
			return o.open(record);
		} catch (RuntimeException ex) {
			return OpenResult.unsupported("The Designer integration failed: " + ex.getClass().getSimpleName());
		}
	}
}
