package org.brlog.fuzzyfind;

import org.brlog.fuzzyfind.connector.CredentialScrubber;
import org.brlog.fuzzyfind.index.CacheLocator;
import org.eclipse.core.runtime.IStatus;
import org.eclipse.core.runtime.Plugin;
import org.eclipse.core.runtime.Status;
import org.osgi.framework.BundleContext;

/** Bundle activator and the single logging entry point; log text is always credential-scrubbed. */
public class Activator extends Plugin {
	public static final String PLUGIN_ID = "org.brlog.fuzzyfind"; //$NON-NLS-1$

	private static volatile Activator plugin;

	@Override
	public void start(BundleContext context) throws Exception {
		super.start(context);
		plugin = this;
	}

	@Override
	public void stop(BundleContext context) throws Exception {
		try {
			FuzzyFindServices.shutdown(); // cancels running scans; never throws
		} catch (RuntimeException | LinkageError e) {
			log(IStatus.WARNING, "Error while stopping FuzzyFind", e); //$NON-NLS-1$
		} finally {
			plugin = null;
			super.stop(context);
		}
	}

	/** @return the running instance, or null when the bundle is not active (e.g. plain unit tests) */
	public static Activator getDefault() {
		return plugin;
	}

	/**
	 * Index cache root: {@code <plug-in state location>/index}.
	 *
	 * @throws IllegalStateException if the bundle is not active (before start, after stop, plain unit tests)
	 */
	public static CacheLocator cacheLocator() {
		Activator a = plugin;
		if (a == null) {
			throw new IllegalStateException("FuzzyFind bundle is not active"); //$NON-NLS-1$
		}
		try {
			return new CacheLocator(a.getStateLocation().toFile().toPath().resolve("index")); //$NON-NLS-1$
		} catch (RuntimeException e) { // state location of a stopping bundle
			throw new IllegalStateException("FuzzyFind bundle is not active", e); //$NON-NLS-1$
		}
	}

	public static void logInfo(String message) {
		log(IStatus.INFO, message, null);
	}

	public static void logWarning(String message, Throwable t) {
		log(IStatus.WARNING, message, t);
	}

	public static void logError(String message, Throwable t) {
		log(IStatus.ERROR, message, t);
	}

	/**
	 * Logs a scrubbed message. The throwable is reduced to its class name and scrubbed message; it is NOT attached,
	 * because HTTP client exceptions can embed URLs with credentials or headers in their text or causes.
	 */
	public static void log(int severity, String message, Throwable t) {
		String text = message == null ? "" : message;
		if (t != null) {
			text += " (" + t.getClass().getName() + (t.getMessage() == null ? "" : ": " + t.getMessage()) + ")";
		}
		text = CredentialScrubber.scrub(text);
		Activator a = plugin;
		try {
			if (a != null) {
				a.getLog().log(new Status(severity, PLUGIN_ID, text));
				return;
			}
		} catch (RuntimeException | LinkageError e) {
			// bundle stopping: fall through to stderr
		}
		if (severity >= IStatus.WARNING) {
			System.err.println("[" + PLUGIN_ID + "] " + text); //$NON-NLS-1$ //$NON-NLS-2$
		}
	}
}
