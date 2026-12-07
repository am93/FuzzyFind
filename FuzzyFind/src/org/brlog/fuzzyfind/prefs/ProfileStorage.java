package org.brlog.fuzzyfind.prefs;

import java.io.IOException;

/** Minimal text storage behind {@link ProfilesStore}; the production one is backed by the instance preferences. */
public interface ProfileStorage {
	/** @return the stored document or null if nothing was stored yet */
	String read();

	/** Replaces the stored document; implementations flush so that the write is durable. */
	void write(String document) throws IOException;
}
