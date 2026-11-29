// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

/**
 * The tip of the automatic switch to a newly plugged HDMI source, as the stock XRMService shows it on every XGIMI family
 * (hdmi/SignalChangeReceiver.onSignalIn -> hdmi/view/HDMITipWindowManager + HDMITipView; the same code on Z9X
 * V6.15.62, HB G0130 / G0148, X50 / TITAN 1.3.38, RS30, Play 6 v1.8.127):
 * <ul>
 *   <li>{@link #show}: the tip "About to switch to HDMI 1, press [Back] to cancel" in a window that takes the keys;
 *       {@link #SWITCH_MS} later the switch (HDMITipView.TIME_DELAY 3000, WHAT_DELAY). A newer plug replaces the tip
 *       and starts the time again (HDMITipWindowManager.show cancels first).</li>
 *   <li>Back: the tip consumes its DOWN and its UP (HDMITipView.dispatchKeyEvent returns true for KEYCODE_BACK); the UP
 *       cancels: "Switch cancelled" in a window that no longer takes keys, gone {@link #CANCELLED_MS} later
 *       (WHAT_DELAY_CANCEL), no switch. Lumen key rule: only an UP whose DOWN the tip saw cancels. Every other key is
 *       left unhandled, as stock (super.dispatchKeyEvent of an empty FrameLayout): the system's fallback still changes
 *       the volume, and nothing reaches the screen below the focused tip.</li>
 *   <li>HOME or recent apps (ACTION_CLOSE_SYSTEM_DIALOGS reason homekey / recentapps) and a signal out while the tip
 *       is up: the same cancel (InnerReceiver, SignalChangeReceiver.onSignalOut -> showCancelHubTipDialog); while the
 *       cancel card is up they only take it away (stock cancelShowing() keeps it from being shown twice).</li>
 *   <li>Lumen only: screen off and the projector's lamp-only standby take the tip away at once, no switch (stock checks
 *       its sleep stage when the time is up; HdmiWatcher drops every pending switch there).</li>
 * </ul>
 * Plain Java (host-tested, virtual time through {@link Out#post}); {@link PlugTipWindow} draws it, HdmiWatcher feeds it.
 * Main thread.
 */
final class PlugTip {
    /** Stock HDMITipView.TIME_DELAY: the switch this long after the tip. */
    static final long SWITCH_MS = 3000;
    /** Stock HDMITipView.cancel(): the cancel card goes this long after it shows. */
    static final long CANCELLED_MS = 3000;
    static final int KEYCODE_BACK = 4;
    static final String REASON_HOME = "homekey", REASON_RECENTS = "recentapps";

    enum Phase { NONE, TIP, CANCELLED }

    /** What the tip does on screen and to the inputs; PlugTipWindow on the device, a fake in the test. */
    interface Out {
        /** The tip for the input named {@code name}, in a window that takes the keys. */
        void tip(String name);
        /** The cancel card, in a window that does not take keys. */
        void cancelled();
        /** No window. */
        void hide();
        /** The one timer: {@link #onTimer} {@code ms} from now (replaces a pending one). */
        void post(long ms);
        void unpost();
        /** The time is up: open the input (HdmiWatcher checks every rule again first). */
        void switchTo(String inputId);
        void log(String line);
    }

    private final Out out;
    private Phase phase = Phase.NONE;
    private String input;
    /** The tip saw the DOWN of the Back key that is held now. */
    private boolean backDown;

    PlugTip(Out out) {
        this.out = out;
    }

    Phase phase() { return phase; }

    /** The input the tip is up for, null without a tip. */
    String input() { return phase == Phase.TIP ? input : null; }

    /** A plug that may switch: the tip for {@code inputId}, the switch {@link #SWITCH_MS} later. */
    void show(String inputId, String name) {
        out.unpost();
        phase = Phase.TIP;
        input = inputId;
        backDown = false;
        out.tip(name);
        out.post(SWITCH_MS);
        out.log("tip for " + inputId + " (" + name + "): switch in " + SWITCH_MS + " ms, Back cancels");
    }

    /** The timer of {@link Out#post}. */
    void onTimer() {
        if (phase == Phase.TIP) {
            String id = input;
            close();
            out.log("time is up: switch to " + id);
            out.switchTo(id);
        } else if (phase == Phase.CANCELLED) {
            close();
        }
    }

    /**
     * A key the tip's window got (only while it takes keys, {@link Phase#TIP}). True when the tip consumed it: Back
     * only, as stock; every other key is left to the system.
     */
    boolean onKey(int keyCode, boolean down, int repeat) {
        if (keyCode != KEYCODE_BACK) return false;
        if (phase != Phase.TIP) return true;
        if (down) {
            if (repeat == 0) backDown = true;
            return true;
        }
        if (!backDown) {
            out.log("Back up without its down: ignored");
            return true;
        }
        backDown = false;
        cancel("Back");
        return true;
    }

    /** ACTION_CLOSE_SYSTEM_DIALOGS: HOME and recent apps cancel (any other reason is ignored, as stock). */
    void onCloseSystemDialogs(String reason) {
        if (!REASON_HOME.equals(reason) && !REASON_RECENTS.equals(reason)) return;
        cancel(reason);
    }

    /** An HDMI input lost its signal (stock: any input, onSignalOut). */
    void onSignalOut(String inputId) {
        cancel("signal out of " + inputId);
    }

    /** Lumen: screen off / standby / setting off: no tip, no card, no switch. */
    void dismiss(String why) {
        if (phase == Phase.NONE) return;
        out.log("dismissed: " + why);
        close();
    }

    /** Stock showCancelHubTipDialog: the tip turns into the cancel card; a cancel card on screen just goes. */
    private void cancel(String why) {
        if (phase == Phase.TIP) {
            out.unpost();
            phase = Phase.CANCELLED;
            backDown = false;
            out.cancelled();
            out.post(CANCELLED_MS);
            out.log("cancelled (" + why + "): no switch to " + input);
        } else if (phase == Phase.CANCELLED) {
            close();
        }
    }

    private void close() {
        out.unpost();
        phase = Phase.NONE;
        input = null;
        backDown = false;
        out.hide();
    }
}
