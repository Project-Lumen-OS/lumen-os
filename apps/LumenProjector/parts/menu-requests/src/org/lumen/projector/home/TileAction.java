// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.home;

/** The requests from outside that are no page of the menu, and when one is not run. Plain Java (TileActionTest). */
final class TileAction {
    private TileAction() {}

    static final String AUTOFOCUS = "autofocus";
    /** The short press of the power key (the id is older than its meaning). */
    static final String SLEEP = "lamp_standby";

    /**
     * A press this soon after a key woke the projector from the lamp-only standby belongs to the wake (the window of
     * PowerKey.WAKE_GUARD_MS). Without it OK wakes the projector, Home gets the same OK on its Sleep tile some 360 ms later and it
     * sleeps again, over and over.
     */
    static final long WAKE_GUARD_MS = 1500;

    /** Why a request ({@code action} null: a place of the menu) is not run now, null when it is. */
    static String refused(String action, boolean standby, long msSinceWake) {
        if (standby) return "standby";
        return SLEEP.equals(action) && msSinceWake < WAKE_GUARD_MS ? msSinceWake + " ms after a standby wake" : null;
    }
}
