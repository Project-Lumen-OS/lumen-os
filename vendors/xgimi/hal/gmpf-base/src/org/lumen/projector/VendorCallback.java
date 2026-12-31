// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.util.Log;

/**
 * A callback that a part of the app gives to the vendor: after every connection, because a vendor that starts again knows of none, and
 * again while the vendor does not take it, because the part hears nothing without it.
 */
public final class VendorCallback {
    private static final int TRIES = 10;
    private static final long AGAIN_MS = 3_000, LATER_MS = 30_000;

    private final String tag, what;
    private final Hal.Task giving;
    /** Nothing ends the tries but the vendor. */
    private final boolean insists;
    /** The last connection: a try for the one before it has nothing to do any more. */
    private volatile Object connection;

    private VendorCallback(String tag, String what, Hal.Task giving, boolean insists) {
        this.tag = tag;
        this.what = what;
        this.giving = giving;
        this.insists = insists;
    }

    /** The start of the app. {@code giving}: the call that gives the callback, nothing on a projector without it. */
    public static void keep(String tag, String what, Hal.Task giving) { Hal.addConnectedListener(new VendorCallback(tag, what, giving, false)::connected); }

    /** As {@link #keep}, for a callback that a protection hangs on: it is given until the vendor takes it, however long that is. */
    public static void insist(String tag, String what, Hal.Task giving) { Hal.addConnectedListener(new VendorCallback(tag, what, giving, true)::connected); }

    private void connected() {
        connection = new Object();
        give(connection, TRIES, 0);
    }

    private void give(Object to, int left, long in) {
        Hal.runDelayed((g, g2) -> {
            if (to != connection) return;
            try {
                giving.run(g, g2);
            } catch (Exception e) {
                Log.w(tag, what + " not taken, " + (left > 0 ? "tries left " + left : insists ? "asked again in " + LATER_MS / 1000 + " s" : "given up") + ": " + e);
                if (left > 0) give(to, left - 1, AGAIN_MS);
                else if (insists) give(to, 0, LATER_MS);
            }
        }, in);
    }
}
