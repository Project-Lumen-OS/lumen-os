// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.Context;
import android.os.PowerManager;
import android.util.Log;

/**
 * Whether Android has its display on, read once, for every family. A state that cannot be read is {@link #UNKNOWN}: neither on nor off.
 *
 * <p>The one rule for it: an unknown state never makes light and never moves a motor. What lights the lamp, gives a light level back or starts
 * a motor asks {@link #isOn}, so a sleeping projector stays dark; a lamp-off goes on until {@link #isOn}; the window that covers the picture for
 * the eyes of somebody stays until {@link #isOff}. Everything else that only skips its work on a dark projector (a notice, a key) asks
 * {@link #isOff} too.
 */
public enum ScreenState {
    ON, OFF, UNKNOWN;

    /** Any thread. */
    public static ScreenState now(Context c) {
        try {
            return of(c.getSystemService(PowerManager.class));
        } catch (RuntimeException e) {
            Log.w("LumenPower", "screen state: " + e);
            return UNKNOWN;
        }
    }

    static ScreenState of(PowerManager pm) {
        if (pm == null) return UNKNOWN;
        try {
            return pm.isInteractive() ? ON : OFF;
        } catch (RuntimeException e) {
            Log.w("LumenPower", "screen state: " + e);
            return UNKNOWN;
        }
    }

    /** Surely on. */
    public boolean isOn() { return this == ON; }

    /** Surely off. */
    public boolean isOff() { return this == OFF; }
}
