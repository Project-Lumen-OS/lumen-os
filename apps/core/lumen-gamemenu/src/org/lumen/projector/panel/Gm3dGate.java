// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

/**
 * What the game menu card shows for a console (plain Java, main thread): the real-time model (Gm3dView) or the still
 * picture (GmPicture). The picture holds the card while the model loads, and stays when the model is switched off
 * (debug.lumen.gm3d=0), the window has no GPU drawing, the model does not come up in READY_MS, or GL fails. A GL
 * failure keeps this menu on the picture; a hard one (EGL, shader, upload) keeps the whole process on it.
 */
final class Gm3dGate {
    static final int OFF = 0, PENDING = 1, LIVE = 2, STILL = 3;
    /** The model must draw its first frame within this time after the menu asked for it. */
    static final long READY_MS = 2500;

    /** A hard GL failure happened in this process: no more tries until it restarts. */
    static volatile boolean sBroken;

    private int state = OFF;
    private String theme;
    private long since;
    private boolean failedHere;

    int state() { return state; }

    /**
     * The card now shows {@code theme} (a console). True: start the model, the picture stays until it is ready; false:
     * there is only the picture.
     */
    boolean begin(String theme, boolean enabled, boolean gpu, long now) {
        this.theme = theme;
        since = now;
        if (!enabled || !gpu || failedHere || sBroken) {
            state = STILL;
            return false;
        }
        state = PENDING;
        return true;
    }

    /** The card shows no console (a computer icon). */
    void off() {
        state = OFF;
        theme = null;
    }

    /** The model drew its first frame of {@code t}. */
    void ready(String t) {
        if (state == PENDING && t != null && t.equals(theme)) state = LIVE;
    }

    /**
     * The model failed for {@code t}. True when the card must show the picture now (it shows {@code t} and was not on
     * the picture yet).
     */
    boolean failed(String t, boolean hard) {
        failedHere = true;
        if (hard) sBroken = true;
        if (t == null || !t.equals(theme) || state == STILL) return false;   // off() forgets the theme
        state = STILL;
        return true;
    }

    /** Checked on every draw: true once when the model missed READY_MS (the card must show the picture now). */
    boolean timedOut(long now) {
        if (state != PENDING || now - since < READY_MS) return false;
        failedHere = true;
        state = STILL;
        return true;
    }

    /** The card draws the still picture. */
    boolean still() { return state == STILL; }

    /** The model is on screen. */
    boolean live() { return state == LIVE; }

    /** Waiting for the model's first frame (the card keeps checking the time). */
    boolean pending() { return state == PENDING; }
}
