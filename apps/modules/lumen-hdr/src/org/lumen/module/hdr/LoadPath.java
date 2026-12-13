// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.hdr;

import java.util.HashMap;
import java.util.Map;

import org.lumen.moduleapi.CorePort;
import org.lumen.moduleapi.CoreProtocol;

/**
 * Which way the kernel module gets into the kernel on this unit, decided in this one place:
 * <ul>
 * <li>{@link #CORE_KMOD}: Lumen Core has the capability kmod (Core API 7) and the image has its root loader: Core loads
 *     the hub client after its own checks ({@link KmodLoader}); no debugging setting, no prompt;</li>
 * <li>{@link #LEGACY_ROOT}: an older image (no Core, Core API below 7, no kmod capability, or a newer Core from the
 *     Store on an image without the loader: kmod.info answers no_loader): the old self-contained module through the
 *     unit's own adbd ({@link LegacyRootLoader}: network + Rooted debugging, the RSA prompt once).</li>
 * </ul>
 * Plain Java: the host test runs it against answers of Core.
 */
enum LoadPath {
    CORE_KMOD, LEGACY_ROOT;

    /** The first Core API level with the capability kmod. */
    static final int KMOD_API = 7;
    /** The kmod capability's info verb (its answer decides between the two). */
    static final String KMOD_INFO = CoreProtocol.CAP_KMOD + CoreProtocol.CAPABILITY_SEPARATOR + CoreProtocol.KMOD_INFO;

    /** From Core's info answer and, when Core has kmod, its kmod.info answer (null when not asked). */
    static LoadPath choose(Map<String, Object> info, Map<String, Object> kmodInfo) {
        if (!hasKmod(info) || !CorePort.ok(kmodInfo)) return LEGACY_ROOT;
        return CoreProtocol.KMOD_NO_LOADER.equals(kmodInfo.get(CoreProtocol.KEY_REASON)) ? LEGACY_ROOT : CORE_KMOD;
    }

    /** Core answers at level {@link #KMOD_API} or newer and lists the capability kmod. */
    static boolean hasKmod(Map<String, Object> info) {
        if (!CorePort.ok(info) || CorePort.i(info, CoreProtocol.KEY_API, 0) < KMOD_API) return false;
        Object caps = info.get(CoreProtocol.KEY_CAPABILITIES);
        if (!(caps instanceof String[])) return false;
        for (String c : (String[]) caps) if (CoreProtocol.CAP_KMOD.equals(c)) return true;
        return false;
    }

    /** Asks Core (blocks: never on the main thread). */
    static LoadPath ask(CorePort core) {
        Map<String, Object> info = core.call(CoreProtocol.OP_INFO, new HashMap<>());
        return choose(info, hasKmod(info) ? core.call(KMOD_INFO, new HashMap<>()) : null);
    }
}
