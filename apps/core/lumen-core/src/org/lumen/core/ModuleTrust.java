// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.Collection;
import java.util.Set;

import org.lumen.moduleapi.Signers;

/**
 * Which installed packages Lumen Core takes as Store modules: a package signed by
 * the Lumen module key (the knownCerts list), or a Lumen app of the module namespace {@link #PREINSTALLED_PREFIX}
 * signed by this image's platform key, the projector app's own signer: one an older image carries (Dynamic laser on the
 * MT9681 models, the network API app) or the same app the Store installed on a bare image (2026-12-16: the
 * network API app left the images; its Store builds are signed per model by that key, which only Lumen holds). A
 * platform-signed package outside the namespace, or any other signer, is not a module. Plain Java: ModuleScan hands
 * over the package facts.
 */
public final class ModuleTrust {
    /** The package namespace of the modules an image or the Store may carry signed by the platform key. */
    public static final String PREINSTALLED_PREFIX = "org.lumen.module.";

    private ModuleTrust() {}

    /**
     * @param signers     the package's signing certificate digests
     * @param moduleCerts the Lumen module key digests this Core trusts
     * @param imageCerts  this image's platform key digests (the Core's own signer)
     */
    public static boolean module(String pkg, Collection<String> signers, Set<String> moduleCerts, Set<String> imageCerts) {
        if (pkg == null) return false;
        if (Signers.anyTrusted(signers, moduleCerts)) return true;
        return pkg.startsWith(PREINSTALLED_PREFIX) && Signers.anyTrusted(signers, imageCerts);
    }
}
