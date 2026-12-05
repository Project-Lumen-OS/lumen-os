// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

/**
 * Manual focus as the stock X50 remote overlay moves the lens (SystemUI FocusAdjust; plain Java, host-tested, one
 * thread: Focuser's). FocusAdjust.showFocusAdjust sends manualFocus(17) once when the overlay opens; in the overlay
 * (newVontrolAf) a LEFT key DOWN sends 1 (nearer), a RIGHT key DOWN 0 (farther) and the key UP 2 (stop). The motor
 * runs while the key is held, so a short press is a short step. The menu's former step (1 or 0, 400 ms, 2: the
 * newsettings FocusViewModel pulse) moved the lens for 400 ms per press, too coarse.
 * Lumen additions, all of them stops: a key repeat sends nothing (the motor already runs; stock re-sends 1 / 0 on
 * every repeat) and only feeds Focuser's watchdog, which stops the lens when neither a repeat nor the UP comes within
 * WATCHDOG_MS; a failed stop stays pending (moving() true) and is retried; closing the overlay stops a moving lens.
 * A 2 is sent only when a move may run: any manualFocus call ends a running vendor autofocus.
 */
final class FocusHold {
    /** No key repeat and no UP for this long while moving: stop (the first repeat comes after ~400-500 ms). */
    static final long WATCHDOG_MS = 700;
    /** A stop that failed is sent again every STOP_RETRY_MS, at most STOP_RETRIES times. */
    static final long STOP_RETRY_MS = 200;
    static final int STOP_RETRIES = 10;

    private final Hal h;
    /** FOCUS_NEAR / FOCUS_FAR while the lens may move (also while a failed stop is pending), else -1. */
    private int dir = -1;

    FocusHold(Hal h) {
        this.h = h;
    }

    boolean moving() {
        return dir >= 0;
    }

    /** The overlay opens: stock showFocusAdjust manualFocus(17). */
    void enter() throws Exception {
        h.manualFocus(Hal.FOCUS_ENTER);
    }

    /**
     * A focus key DOWN (repeat 0): 1 nearer / 0 farther. The same direction while already moving sends nothing; the
     * other direction is sent at once as stock does. Marked moving before the call, so a call that fails half way
     * still gets its stop.
     */
    void press(int d) throws Exception {
        if (d != Hal.FOCUS_NEAR && d != Hal.FOCUS_FAR) throw new IllegalArgumentException("focus direction " + d);
        if (dir == d) return;
        dir = d;
        h.manualFocus(d);
    }

    /**
     * The key UP, the watchdog, focus loss or the overlay closing: manualFocus(2) when a move may run. The state is
     * cleared only after the stop went through; false = nothing was moving.
     */
    boolean stop() throws Exception {
        if (dir < 0) return false;
        h.manualFocus(Hal.FOCUS_STOP);
        dir = -1;
        return true;
    }
}
