// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.sys;

import java.util.Locale;

/**
 * Lumen OS 1.0.1: did this boot follow a restart that nobody started at the remote? Plain Java (the
 * reason strings are read by the caller), host test test/uires (sh test/uires/run.sh).
 *
 * Unattended restarts: the updater and its boot gate (init "reboot,lumen-ota", "reboot,lumen-ota-rollback",
 * "reboot,lumen-ota-stuck"), the interface resolution change and its boot fallback ("reboot,lumen-uires*",
 * display.UiResolution), the boot rescue and the installer (lumen_rescue.sh "reboot,fastboot", fastbootd's
 * own "reboot,from_fastboot", "reboot,bootloader") and Android's RescueParty. After those the remote is
 * simply asleep (it reconnects at its first key), so RemoteAutoPair does not ask for it.
 *
 * Where Android 14 keeps the reason (bootstat): sys.boot.reason (this boot, e.g. "reboot,lumen-ota"),
 * sys.boot.reason.last (the reason init persisted at the last orderly reboot), persist.sys.boot.reason
 * (that persisted value, cleared by bootstat early in the boot) and ro.boot.bootreason (the bootloader's).
 */
public final class BootReason {
    private BootReason() {}

    /** Substrings (lower case) of the reasons above; "lumen-ota" also covers -rollback, -stuck and -coldback, "lumen-core" is the return to the Core of the image. */
    private static final String[] UNATTENDED = {"lumen-ota", "lumen-core", "lumen-uires", "fastboot", "bootloader", "rescue",
        "z9x-ota", "z9x-uires"};   // lumen-compat(3.0): the first start after an update from an older image carries its reason


    /** The first of {@code reasons} that names an unattended restart (trimmed, as given), or null. */
    public static String unattended(String... reasons) {
        if (reasons == null) return null;
        for (String r : reasons) {
            if (r == null) continue;
            String s = r.trim().toLowerCase(Locale.ROOT);
            if (s.isEmpty()) continue;
            for (String u : UNATTENDED) {
                if (s.contains(u)) return r.trim();
            }
        }
        return null;
    }
}
