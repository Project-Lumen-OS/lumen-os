// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.Collection;
import java.util.Set;

import org.lumen.moduleapi.Signers;

/**
 * Which installed packages Lumen Core takes as Store modules: a package signed by
 * the Lumen module key (the knownCerts list), or a module the image itself carries, i.e. a preinstalled (system)
 * package of the module namespace {@link #PREINSTALLED_PREFIX} signed by this image's platform key, the projector
 * app's own signer (Dynamic laser on the MT9681 models: it ships in the image and the Store updates it per model like
 * the other Lumen apps). A platform-signed package outside the image or the namespace, or any other signer, is not a
 * module. Plain Java: ModuleScan hands over the package facts.
 */
public final class ModuleTrust {
    /** The package namespace of the modules an image may carry. */
    public static final String PREINSTALLED_PREFIX = "org.lumen.module.";

    private ModuleTrust() {}

    /**
     * @param signers      the package's signing certificate digests
     * @param preinstalled the package is part of the system image (an update of it included)
     * @param moduleCerts  the Lumen module key digests this Core trusts
     * @param imageCerts   this image's platform key digests (the Core's own signer)
     */
    public static boolean module(String pkg, Collection<String> signers, boolean preinstalled, Set<String> moduleCerts,
            Set<String> imageCerts) {
        if (pkg == null) return false;
        if (Signers.anyTrusted(signers, moduleCerts)) return true;
        return preinstalled && pkg.startsWith(PREINSTALLED_PREFIX) && Signers.anyTrusted(signers, imageCerts);
    }
}
