package org.brlog.fuzzyfind.index;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.EnumSet;
import java.util.Set;

/**
 * Best-effort owner-only permissions (directories rwx------, files rw-------) for the on-disk index, which holds
 * package and service names. On file systems without POSIX attributes (Windows) every method degrades to the plain
 * operation; a failure to restrict permissions never fails a scan.
 */
final class OwnerOnly {
	private static final boolean POSIX = FileSystems.getDefault().supportedFileAttributeViews().contains("posix");
	private static final Set<PosixFilePermission> DIR = PosixFilePermissions.fromString("rwx------");
	private static final Set<PosixFilePermission> FILE = PosixFilePermissions.fromString("rw-------");

	private OwnerOnly() {
	}

	static boolean supported() {
		return POSIX;
	}

	private static FileAttribute<?>[] attrs(Set<PosixFilePermission> perms) {
		return POSIX ? new FileAttribute<?>[] { PosixFilePermissions.asFileAttribute(perms) } : new FileAttribute<?>[0];
	}

	/** Like {@link Files#createDirectories}, creating every missing directory owner-only. */
	static void createDirectories(Path dir) throws IOException {
		Files.createDirectories(dir, attrs(DIR));
		restrict(dir, DIR);
	}

	/** Like {@link Files#createDirectory}, owner-only. */
	static void createDirectory(Path dir) throws IOException {
		Files.createDirectory(dir, attrs(DIR));
	}

	/** Creates the (empty) file owner-only if it does not exist; an existing file keeps its content. */
	static void createFile(Path file) throws IOException {
		try {
			Files.createFile(file, attrs(FILE));
		} catch (FileAlreadyExistsException e) {
			restrict(file, FILE);
		}
	}

	/** Restricts an existing regular file; silently does nothing where unsupported or on failure. */
	static void restrictFile(Path file) {
		restrict(file, FILE);
	}

	private static void restrict(Path p, Set<PosixFilePermission> perms) {
		if (!POSIX) {
			return;
		}
		try {
			Files.setPosixFilePermissions(p, EnumSet.copyOf(perms));
		} catch (IOException | RuntimeException e) {
			// best effort only
		}
	}
}
