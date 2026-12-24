// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.source;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.UserManager;
import android.util.Log;

import org.lumen.core.BootSourceHandover;
import org.lumen.hdmiports.HdmiPorts;
import org.lumen.privacy.OlderImage;
import org.lumen.projector.Family;

/** The Android side of {@link BootSourceHandover}: after a start, in an older image only, off the main thread. */
public final class BootSourceMove {
    private BootSourceMove() {}

    public static void onBootCompleted(Context ctx) {
        if (!OlderImage.here()) return;
        Context c = ctx.getApplicationContext();
        new Thread(() -> move(c), Family.THREAD_PREFIX + "-bootsource").start();
    }

    private static void move(Context c) {
        try {
            if (!c.getSystemService(UserManager.class).isUserUnlocked()) return;      // the old choice lies behind the lock
            SharedPreferences old = c.getSharedPreferences("boot_source", Context.MODE_PRIVATE);
            int port = old.getInt("source", 0);
            boolean done = BootSourceHandover.move(port, new BootSourceHandover.Hdmi() {
                @Override public Integer get() {
                    Bundle b = HdmiPorts.prefs(c);
                    return b == null || !b.containsKey(HdmiPorts.BOOT_SOURCE) ? null : b.getInt(HdmiPorts.BOOT_SOURCE);
                }

                @Override public boolean set(int to) {
                    return HdmiPorts.setBootSource(c, to);
                }
            });
            if (done) old.edit().putInt("source", 0).apply();
            if (port != 0) Log.i(Family.TAG_PREFIX + "BootSource", "power-on source HDMI " + port + (done ? " is with the HDMI app" : " waits"));
        } catch (Throwable t) {
            Log.w(Family.TAG_PREFIX + "BootSource", "power-on source: " + t);
        }
    }
}
