// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import android.content.Context;
import android.os.PowerManager;
import android.os.SystemProperties;
import android.util.Log;

import java.util.function.BooleanSupplier;

/**
 * The restart that a staged Lumen Core update waits for, from its page in the Store.
 *
 * <p>Lumen OS Live runs beside the system of the maker, and a restart ends it. That way the update is lost: the other
 * system starts first and closes the checkpoint of /metadata that Android applies a staged update under, so the next
 * start of Live throws it away (StagingManager, "Reverting back to safe state"; seen on an RS30 Pro Flagship on 2026-12-24).
 * So Live is asked for one more start first, and the projector comes back into it at once. The start after that is the
 * other system again, as always.
 */
final class Restart {
    /** Android's own reason for a restart that the user asked for. */
    private static final String REASON = PowerManager.SHUTDOWN_USER_REQUESTED;

    private Restart() {}

    /** Lumen OS Live: this system runs from an image beside the installed one. */
    static boolean live() {
        return "1".equals(SystemProperties.get("ro.gsid.image_running", ""));
    }

    /**
     * Restarts so that the update is taken. In Live only if one more start of it is certain: {@code again} asks for it.
     * False when it is not. What was asked for is taken back then ({@code undo}), and also when the restart fails.
     */
    static boolean run(boolean live, BooleanSupplier again, Runnable undo, Runnable restart) {
        if (live && !again.getAsBoolean()) {
            undo.run();
            return false;
        }
        try {
            restart.run();
            return true;
        } catch (RuntimeException e) {
            if (live) undo.run();
            throw e;
        }
    }

    /** android.os.image.DynamicSystemManager.setEnable(enable, oneShot), a call for system apps that no header of ours has. */
    private static boolean set(Context c, boolean on) {
        try {
            Object images = c.getSystemService("dynamic_system");
            return images != null && Boolean.TRUE.equals(images.getClass().getMethod("setEnable", boolean.class, boolean.class).invoke(images, on, on));
        } catch (ReflectiveOperationException e) {
            Log.w(Installer.TAG, "one more start of Lumen OS Live: " + (e.getCause() != null ? e.getCause() : e));
            return false;
        }
    }

    /** Worker thread: both calls may block. */
    static boolean now(Context c) {
        try {
            return run(live(), () -> {
                boolean once = set(c, true);
                Log.i(Installer.TAG, "one more start of Lumen OS Live: " + once);
                return once;
            }, () -> set(c, false), () -> c.getSystemService(PowerManager.class).reboot(REASON));
        } catch (RuntimeException e) {
            Log.w(Installer.TAG, "restart for the update: " + e);
            return false;
        }
    }
}
