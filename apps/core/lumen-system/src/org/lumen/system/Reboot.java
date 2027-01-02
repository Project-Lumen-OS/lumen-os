// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.system;

import android.content.Context;
import android.os.PowerManager;

/**
 * The restart of the projector with its reason. Android hands the reason through init to the kernel, and on some projectors the kernel hands it to the boot loader, which
 * starts Android again only for the reasons that it knows and switches the projector off for all others. The image of such a model names the word that has to
 * stand in front ({@link #WORD}), so every restart with a reason goes through here. The scripts of the image do the same (release/ota/image/lumen_ota.sh, restart).
 */
public final class Reboot {
    /** Empty on a projector whose boot loader takes any reason. */
    static final String WORD = "ro.lumen.restart_word";
    /** ShutdownThread writes it before the broadcast: 1 for a restart or 0, then the reason. */
    private static final String REQUESTED = "sys.shutdown.requested";

    private Reboot() {}

    /** Restarts, blocks until the system goes down. Needs REBOOT (platform signature). */
    public static void now(Context c, String why) { c.getSystemService(PowerManager.class).reboot(reason(why)); }

    /** {@link #now} for a button: the main thread goes on while the system goes down, which can take longer than Android waits for a window. */
    public static void pressed(Context c, String why) { new Thread(() -> now(c, why), "lumen-reboot").start(); }

    /** {@code why} as this projector needs it. */
    public static String reason(String why) { return front() + why; }

    /** The shutdown that goes on now: 1 for a restart or 0, and the reason as {@link #now} got it. Empty if none was asked for. */
    public static String requested() {
        String all = Props.get(REQUESTED), front = front();
        return !front.isEmpty() && all.startsWith("1" + front) ? "1" + all.substring(1 + front.length()) : all;
    }

    private static String front() {
        String word = Props.get(WORD);
        return word.isEmpty() ? "" : word + ",";
    }
}
