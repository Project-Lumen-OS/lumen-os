// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

/**
 * The update modes of the row "Automatic updates" (2026-12-16), plain Java for the host test (AutoModeTest):
 * Notify only (the default), Download automatically, Install automatically. A unit that never chose a mode follows the
 * default, so an update from a build whose default was Download automatically lands on Notify only; a mode the user
 * saved stays, also Off (no check by itself), which an earlier build offered and the row no longer offers.
 */
final class AutoMode {
    private AutoMode() {}

    /** The saved values (SharedPreferences "auto" of the updater, Store.autoMode); OFF only from an earlier build. */
    static final int OFF = 0, NOTIFY = 1, DOWNLOAD = 2, INSTALL = 3;

    /** The mode of a unit that never chose one. */
    static final int DEFAULT = NOTIFY;

    /** The row's order: each press moves to the next. */
    static final int[] CYCLE = {NOTIFY, DOWNLOAD, INSTALL};

    /** The next mode of the row; Off or an unknown value moves to the first of the cycle. */
    static int next(int mode) {
        for (int i = 0; i < CYCLE.length; i++) if (CYCLE[i] == mode) return CYCLE[(i + 1) % CYCLE.length];
        return CYCLE[0];
    }

    /** The value the row shows: a saved value, or Notify only for a value no build knows. */
    static int shown(int mode) {
        return mode >= OFF && mode <= INSTALL ? mode : DEFAULT;
    }

    /** The periodic check runs by itself (every mode but Off). */
    static boolean checks(int mode) {
        return mode != OFF;
    }

    /** A found update downloads by itself. */
    static boolean downloads(int mode) {
        return mode == DOWNLOAD || mode == INSTALL;
    }

    /**
     * A downloaded update installs by itself, in the idle window (IdleInstall): only Install automatically, and only where
     * the install writes the other half in the background (update_engine); an install in the recovery restarts the
     * projector at once, so there it always waits for the user.
     */
    static boolean installsAlone(int mode, boolean installsAfterRestart) {
        return mode == INSTALL && !installsAfterRestart;
    }

    /**
     * The idle window is free (a whitelist, as every automatic install on a unit): the launcher is the activity in front
     * (under the screensaver when one shows; flattened component names), so no film, game, app or HDMI source is, and
     * nothing plays.
     */
    static boolean idleFree(String home, String front, boolean playing) {
        return home != null && !home.isEmpty() && home.equals(front) && !playing;
    }
}
