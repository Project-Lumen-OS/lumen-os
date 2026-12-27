// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.photos;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * What the Photos setup screen shows for a state (plain Java, host tested): the screen, its actions in order, the
 * one with the focus and where BACK goes. The look is {@link PhotoSetupActivity}'s (lumen-ui TwoPane).
 *   START           USB stick (focus), Remove all photos (when some), Close
 *   SAVING          the bar, Cancel
 *   DONE            how many photos are saved, Done
 *   FAILED          why, Try again (focus), Close
 *   CONFIRM_REMOVE  Remove, Cancel (focus)
 */
final class PhotoView {
    enum State { IDLE, SAVING, DONE, FAILED, CONFIRM_REMOVE }

    enum Screen { START, SAVING, DONE, FAILED, CONFIRM_REMOVE }

    enum Action { USB, REMOVE, CLOSE, CANCEL, DONE, RETRY, REMOVE_YES }

    enum Back { LEAVE, START, CANCEL }

    /** Why a run ended without photos, for the FAILED screen's text. */
    enum Failure { FULL, NO_USB_PHOTOS, FAILED }

    final Screen screen;
    final List<Action> actions;
    final Action focus;

    private PhotoView(Screen s, Action focus, Action... actions) {
        screen = s;
        this.actions = Collections.unmodifiableList(Arrays.asList(actions));
        this.focus = focus;
    }

    static PhotoView of(State st, int count) {
        switch (st == null ? State.IDLE : st) {
            case SAVING:
                return new PhotoView(Screen.SAVING, Action.CANCEL, Action.CANCEL);
            case DONE:
                return new PhotoView(Screen.DONE, Action.DONE, Action.DONE);
            case FAILED:
                return new PhotoView(Screen.FAILED, Action.RETRY, Action.RETRY, Action.CLOSE);
            case CONFIRM_REMOVE:
                return new PhotoView(Screen.CONFIRM_REMOVE, Action.CANCEL, Action.REMOVE_YES, Action.CANCEL);
            case IDLE:
            default:
                return count > 0 ? new PhotoView(Screen.START, Action.USB, Action.USB, Action.REMOVE, Action.CLOSE)
                        : new PhotoView(Screen.START, Action.USB, Action.USB, Action.CLOSE);
        }
    }

    /** BACK: a running copy is stopped; a finished screen or the remove question returns to START. */
    Back back() {
        switch (screen) {
            case SAVING:
                return Back.CANCEL;
            case START:
                return Back.LEAVE;
            default:
                return Back.START;
        }
    }

    /** How a run over {@code total} new photos ended that nobody has stopped: null when it is done, also when only some could be kept. */
    static Failure after(int total, int saved) { return total > 0 && saved == 0 ? Failure.FAILED : null; }

    /** The SAVING bar, 0..1. */
    static float progress(int done, int total) {
        if (total <= 0) return 0f;
        return Math.min(1f, Math.max(0, done) / (float) total);
    }
}
