// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote.keys;

import android.os.SystemClock;
import android.os.SystemProperties;

/**
 * The update's finishing window (2026-12-02): the updater (apps/core/lumen-updater Finish) copies the vendor's
 * read-write config partition into the updated half as its last step, a few seconds, and asks that nobody switches an
 * input or changes the picture meanwhile. Its full-screen notice takes every key a window can get; the global keys
 * (Source, gear, the HDMI and picture keys) go to the projector app's KeyReceiver instead, which asks
 * {@link KeyBind#onGlobalKey} first: while the hold is on, every one of them is held there (power excepted).
 * <p>
 * The updater writes {@value #PROP} = the end of the hold on the elapsedRealtime clock (ms) and clears it when the step
 * ends. A hold never outlives that end, and an end more than {@link #MAX_MS} away counts as no hold at all, so a
 * crashed or stale updater can never keep the remote held. Any thread, cheap (one property read).
 */
public final class UpdateHold {
    /** Written by org.lumen.updater (UpdateService.finish), read here. */
    public static final String PROP = "sys.lumen.ota.hold";
    /** The longest hold the updater may ask for (its finishing step waits at most this long). */
    public static final long MAX_MS = 120_000L;

    private UpdateHold() {}

    /** The updater's finishing step holds the remote right now; false when unreadable. */
    public static boolean active() {
        try {
            return held(SystemProperties.get(PROP, ""), SystemClock.elapsedRealtime());
        } catch (Throwable t) {
            return false;
        }
    }

    /** {@code value} = the hold's end (elapsedRealtime ms): held until then, never longer than {@link #MAX_MS} ahead. */
    static boolean held(String value, long now) {
        long until;
        try {
            until = Long.parseLong(value == null ? "" : value.trim());
        } catch (NumberFormatException e) {
            return false;
        }
        return until > now && until - now <= MAX_MS;
    }
}
