// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.util.Log;

import java.io.BufferedReader;
import java.io.FileReader;

/**
 * The HAL side of the JMGO HIDL family for the core's App: JMGO's shark HAL (vendor.hardware.jmgohwmanager@1.0) needs
 * no handshake and no connect step (each call of org.lumen.jmgo.shark.SharkHidl finds the service itself), so the
 * process start has nothing to wait for. One instance per process.
 */
public final class HalController {
    private static final String TAG = Family.TAG_PREFIX + "Hal";
    private static HalController sInstance;

    private HalController() {}

    public static synchronized HalController get(Context c) {
        if (sInstance == null) sInstance = new HalController();
        return sInstance;
    }

    /** App.onCreate: nothing to connect before the modules start. */
    public void start() {
        Log.i(TAG, "shark HAL: no handshake, calls find the service themselves");
    }

    /** App.startModules: no connect hook waits on this family. */
    public void runLateConnectHooks() {
    }

    /** This boot's id (mem.MemoryGuard stores its once-per-boot work with it), null when unreadable. */
    public static String bootId() {
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/sys/kernel/random/boot_id"))) {
            String s = r.readLine();
            return s == null ? null : s.trim();
        } catch (Throwable t) {
            return null;
        }
    }
}
