package org.brlog.fuzzyfind.ui.open;

import org.brlog.fuzzyfind.Activator;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IConfigurationElement;
import org.eclipse.core.runtime.Platform;

/** Builds an {@link OpenerRegistry} from the {@code org.brlog.fuzzyfind.artifactOpener} extension point. */
public final class ExtensionOpeners {
	public static final String EXTENSION_POINT = "org.brlog.fuzzyfind.artifactOpener"; //$NON-NLS-1$

	private ExtensionOpeners() {
	}

	public static OpenerRegistry load() {
		OpenerRegistry reg = new OpenerRegistry();
		loadExtensions(reg);
		// Built-in fallbacks, after all extension contributions: workspace resources (unverified layout guess), then
		// the user-configured command (active only if configured).
		reg.add("*", WorkbenchWorkspaceAccess.createOpener()); //$NON-NLS-1$
		reg.add("*", WorkbenchOpenerSupport.createOpener()); //$NON-NLS-1$
		return reg;
	}

	private static void loadExtensions(OpenerRegistry reg) {
		try {
			for (IConfigurationElement e : Platform.getExtensionRegistry().getConfigurationElementsFor(EXTENSION_POINT)) {
				try {
					Object o = e.createExecutableExtension("class"); //$NON-NLS-1$
					if (o instanceof ArtifactOpener) {
						reg.add(e.getAttribute("types"), (ArtifactOpener) o); //$NON-NLS-1$
					}
				} catch (CoreException | RuntimeException ex) {
					Activator.logWarning("Could not load artifact opener contribution", ex); //$NON-NLS-1$
				}
			}
		} catch (RuntimeException ex) {
			Activator.logWarning("Could not read artifact opener extensions", ex); //$NON-NLS-1$
		}
	}
}
