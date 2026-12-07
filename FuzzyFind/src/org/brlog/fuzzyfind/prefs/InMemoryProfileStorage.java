package org.brlog.fuzzyfind.prefs;

/** Volatile {@link ProfileStorage} (tests, previews). */
public final class InMemoryProfileStorage implements ProfileStorage {
	private String document;

	@Override
	public synchronized String read() {
		return document;
	}

	@Override
	public synchronized void write(String doc) {
		this.document = doc;
	}
}
