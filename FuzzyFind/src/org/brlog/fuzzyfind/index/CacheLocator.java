package org.brlog.fuzzyfind.index;

import java.nio.file.Path;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Pure path arithmetic for the index cache: {@code <root>/<profileId>/gen-<n>/} plus {@code CURRENT} (pointer file)
 * and {@code tmp-<n>/} for generations under construction. No I/O. {@code root} is normally the plug-in state
 * location, see {@link org.brlog.fuzzyfind.Activator#cacheLocator()}.
 */
public final class CacheLocator {
	public static final String CURRENT_POINTER_FILE = "CURRENT";
	private static final Pattern SAFE_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_-]{0,63}");

	private final Path root;

	public CacheLocator(Path root) {
		this.root = Objects.requireNonNull(root, "root").toAbsolutePath().normalize();
	}

	public Path root() {
		return root;
	}

	/** @throws IllegalArgumentException if the id could escape the cache root (anything but a UUID-like token) */
	public Path profileDir(String profileId) {
		if (profileId == null || !SAFE_ID.matcher(profileId).matches()) {
			throw new IllegalArgumentException("Illegal profile id for cache path");
		}
		return root.resolve(profileId);
	}

	public Path currentPointer(String profileId) {
		return profileDir(profileId).resolve(CURRENT_POINTER_FILE);
	}

	public Path generationDir(String profileId, long generation) {
		return profileDir(profileId).resolve("gen-" + generation);
	}

	public Path tempGenerationDir(String profileId, long generation) {
		return profileDir(profileId).resolve("tmp-" + generation);
	}
}
