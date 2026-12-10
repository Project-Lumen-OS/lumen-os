// SPDX-License-Identifier: GPL-3.0-only
// ClipGuard by FenceMan (AVS Forum; github.com/peterbiancardi-fenceman/ClipGuard-Media-Player). This module is a port of
// the DBLE model of ClipGuard (unplugged-VideoRenderer Source/ClipGuard.h, branch clipguard-media-player) for Lumen OS,
// used with his permission under the GNU General Public License version 3 (LICENSE and NOTICE in this folder).
package org.lumen.module.clipguard;

/**
 * The module's loop without Android: every tick the level of the brightest 0.05 % from Lumen Core, ClipGuard's DBLE
 * model, and DBLE off or back through Core. Off is renewed every tick while wanted (Core keeps it as a lease that ends
 * by itself when the module stops calling); back is sent once when the model lets go, and at {@link #stop}.
 */
final class Guard {
    enum Mode {
        OFF("off"), CUT("cut"), DARK("dark");

        final String token;

        Mode(String token) { this.token = token; }

        static Mode of(String t) {
            for (Mode m : values()) if (m.token.equals(t)) return m;
            return OFF;
        }
    }

    /** Lumen Core as the module sees it (CoreLink). */
    interface Core {
        /** The level of the brightest 0.05 % of the latest frame, 0..255; -1 none (no capture, busy, not ready). */
        int level() throws Exception;

        /** DBLE off (renewed while called); false when Core refused (another option holds DBLE, no such row). */
        boolean dbleOff() throws Exception;

        void dbleBack() throws Exception;
    }

    /** Seconds a cut window keeps DBLE off (his "back" frames). */
    static final float BACK_S = 2f;
    /** The dark line of "DBLE only in dark scenes" (his default 0.25). */
    static final float DARK_BELOW = 0.25f;

    private final Core core;
    private final DbleModel model;
    private boolean off;
    private int misses;

    Guard(Core core, boolean lowDble, float dt) {
        this.core = core;
        this.model = new DbleModel(lowDble, dt);
    }

    /** One tick in mode MODE; true while DBLE is off by this module. */
    boolean step(Mode mode) throws Exception {
        if (mode == Mode.OFF) {
            stop();
            return false;
        }
        int lv = core.level();
        if (lv < 0) {                                       // no frame: after a second of none, DBLE back
            if (++misses >= 12 && off) stop();
            return off;
        }
        misses = 0;
        float p = Math.max(0, Math.min(255, lv)) / 255f;
        boolean want = mode == Mode.CUT ? model.cut(p, BACK_S) : model.dark(p, DARK_BELOW);
        if (want) {
            off = core.dbleOff();
        } else if (off) {
            stop();
        }
        return off;
    }

    /** DBLE back if this module took it off. */
    void stop() throws Exception {
        if (!off) return;
        off = false;
        core.dbleBack();
    }
}
