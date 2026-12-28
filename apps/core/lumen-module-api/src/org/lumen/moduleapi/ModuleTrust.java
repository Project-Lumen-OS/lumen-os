// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.moduleapi;

import java.util.Collection;
import java.util.Set;

/**
 * Which installed packages are Store modules, for Lumen Core (their rows, their services, their kernel modules) and for Lumen Store (its switch)
 * alike, and always by the signature that the package has on this projector, whatever the catalog says of it: a package signed by
 * the Lumen module key (the knownCerts list), or a Lumen app of the module namespace {@link #PREINSTALLED_PREFIX}
 * signed by this image's platform key, the own signer of the projector app and of the Store: one an older image carries (Dynamic laser on the
 * MT9681 models, the network API app) or the same app the Store installed on a bare image (the
 * network API app left the images; its Store builds are signed per model by that key, which only Lumen holds). A
 * platform-signed package outside the namespace, or any other signer, is not a module. Plain Java: who asks
 * hands over the package facts.
 */
public final class ModuleTrust {
    /** The package namespace of the modules an image or the Store may carry signed by the platform key. */
    public static final String PREINSTALLED_PREFIX = "org.lumen.module.";

    private ModuleTrust() {}

    /**
     * @param signers     the package's signing certificate digests
     * @param moduleCerts the Lumen module key digests that are trusted
     * @param imageCerts  this image's platform key digests (the own signer of who asks); none known: no package is a module by it
     */
    public static boolean module(String pkg, Collection<String> signers, Set<String> moduleCerts, Set<String> imageCerts) {
        if (pkg == null) return false;
        if (Signers.anyTrusted(signers, moduleCerts)) return true;
        return pkg.startsWith(PREINSTALLED_PREFIX) && Signers.anyTrusted(signers, imageCerts);
    }
}
