// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.content.SharedPreferences;

import org.lumen.menu.LampOff;
import org.lumen.projector.Marks;

import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

/**
 * A {@link LampOff.Marker} in the app's device-protected preferences, keyed by the kernel boot id: it outlives a
 * restart of the app process and tells this boot from an earlier one. It is on the disk before the light goes off ({@link Marks}).
 */
public final class BootMark implements LampOff.Marker {
    private static final String BOOT_ID = "/proc/sys/kernel/random/boot_id";
    private static final String KEY = "boot", NO_NAME = "unknown";

    private final SharedPreferences prefs;
    private final String boot;

    public BootMark(Context c, String prefsName) {
        prefs = c.createDeviceProtectedStorageContext().getSharedPreferences(prefsName, Context.MODE_PRIVATE);
        boot = bootId();
    }

    @Override public boolean thisBoot() { return !boot.isEmpty() && boot.equals(saved()); }

    @Override public boolean earlierBoot() { return !saved().isEmpty() && !boot.equals(saved()); }

    /** A boot without a name is another one for the next start, which then gives the light back. */
    @Override public void keep(Consumer<Boolean> kept) {
        Marks.keepThen(prefs, e -> e.putString(KEY, boot.isEmpty() ? NO_NAME : boot), kept, KEY);
    }

    @Override public void clear() { Marks.paid(prefs, e -> e.remove(KEY)); }

    private String saved() { return prefs.getString(KEY, ""); }

    /** The kernel's id of this boot, "" when it cannot be read. */
    public static String bootId() {
        try (FileInputStream in = new FileInputStream(BOOT_ID)) {
            byte[] b = new byte[64];
            int n = in.read(b);
            return n > 0 ? new String(b, 0, n, StandardCharsets.US_ASCII).trim() : "";
        } catch (Exception e) {
            return "";
        }
    }
}
