// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

/** What one event of the remote power key asks the device for ({@link PowerPress}). */
public enum PowerAction {
    /** Nothing: a repeat, an UP, the rest of a press that woke the projector or gave the light back. */
    NONE,
    /** The press gave the light back ({@link LampOff}) and is used up. */
    RELIGHT,
    /** The power menu (a short press or the hold, {@link PowerKeyChoice}). */
    MENU,
    /** Sleep (a short press or the hold, {@link PowerKeyChoice}). */
    SLEEP,
    /**
     * The open power menu's Sleep: a short press while the menu is open ({@link PowerKeyChoice#shortPress(boolean)}).
     * Never a power off: the remote power key only sleeps (rule), and Lumen's Power off holds the HDMI-CEC wake
     * off until the next start, so a double press that powered off left the HDMI device unable to turn the projector on
     * (a user report).
     */
    MENU_SLEEP
}
