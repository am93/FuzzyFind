package org.brlog.fuzzyfind.ui;

import org.brlog.fuzzyfind.Activator;
import org.brlog.fuzzyfind.model.ArtifactType;
import org.brlog.fuzzyfind.ui.model.IconKeys;
import org.eclipse.core.runtime.FileLocator;
import org.eclipse.core.runtime.Path;
import org.eclipse.jface.resource.ImageDescriptor;
import org.eclipse.jface.resource.ImageRegistry;
import org.eclipse.swt.graphics.Image;
import org.eclipse.swt.widgets.Display;
import org.osgi.framework.Bundle;

/** Image registry for the icons in {@code icons/} (UI thread only). Images are owned by the registry: never dispose. */
public final class Images {
	private static ImageRegistry registry;

	private Images() {
	}

	private static synchronized ImageRegistry registry() {
		if (registry == null) {
			registry = new ImageRegistry(Display.getDefault());
		}
		return registry;
	}

	/** @param key file name without extension, e.g. {@code "service"} or {@link IconKeys#PACKAGE} */
	public static Image get(String key) {
		ImageRegistry r = registry();
		Image img = r.get(key);
		if (img == null) {
			Activator a = Activator.getDefault();
			if (a != null) {
				Bundle b = a.getBundle();
				java.net.URL url = FileLocator.find(b, new Path("icons/" + key + ".png"), null); //$NON-NLS-1$ //$NON-NLS-2$
				if (url != null) {
					r.put(key, ImageDescriptor.createFromURL(url));
					img = r.get(key);
				}
			}
		}
		return img;
	}

	public static Image forType(ArtifactType type) {
		return get(IconKeys.groupFor(type));
	}
}
