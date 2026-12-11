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

        /**
         * The latest captured frame (level 2 Core, frames.stats): {mean (APL), peak (the brightest 0.05 %), its frame
         * number, its age in ms}, all levels 0..255; null when there is none or Core is level 1 (no per-frame stats).
         */
        default int[] frame() throws Exception { return null; }

        /** What the vendor's last DBLE call took in ms as Core measured it; -1 unknown. */
        default int dbleMs() throws Exception { return -1; }
    }

    /**
     * "DBLE back on after", frames of the signal a cut window keeps DBLE off: his default 32 (1.3 s at 24p, the time DBLE
     * itself takes to bring the laser up) in 0..72 (ClipGuard Media Player 1.14.0, ClipGuardPlex DbleCutBack).
     */
    static final int BACK_FRAMES = 32, BACK_MIN = 0, BACK_MAX = 72;
    /**
     * "Dark scene below" of "DBLE only in dark scenes" on the 0..255 level of the brightest 0.05 %: his default 120 in
     * 5..250, steps of 5 (ClipGuardPlex DbleDarkBelow, 2.171.1; it was 65 and an older port's 0.25).
     */
    static final int DARK_BELOW = 120, DARK_MIN = 5, DARK_MAX = 250, DARK_STEP = 5;

    /** The user's values ({@link #BACK_FRAMES}, {@link #DARK_BELOW} until set), clamped by {@link #set}. */
    private int backFrames = BACK_FRAMES, darkBelow = DARK_BELOW;

    /** The model's own pace in {@link #tick} (its time constants are per frame at 12 a second, as {@link #step}). */
    static final long MODEL_MS = 83L;
    /** While off, the lease is renewed this often (Core's lease is 3 s). */
    static final long RENEW_MS = 1000L;
    /** No new frame for this long: the scene rules let go. */
    static final long NO_FRAME_MS = 1000L;

    private final Core core;
    private final DbleModel model;
    private final SceneRules scene;
    private boolean off;
    private int misses;
    private long seq = -1, frameAt = Long.MIN_VALUE, modelAt = Long.MIN_VALUE, renewAt;
    private boolean sceneWant, modelWant;
    private long reactMs = -1;

    Guard(Core core, boolean lowDble, float dt) { this(core, lowDble, dt, new SceneRules()); }

    Guard(Core core, boolean lowDble, float dt, SceneRules scene) {
        this.core = core;
        this.model = new DbleModel(lowDble, dt);
        this.scene = scene;
    }

    /**
     * One tick of the per-frame loop at {@code now} ms (the scene rules on: called about every 16 ms): a new frame from
     * Core goes through the scene rules at once, the model in MODE steps at its own pace ({@link #MODEL_MS}); DBLE off
     * while either wants it (the lease renewed every {@link #RENEW_MS}), back once neither does. True while off.
     */
    boolean tick(Mode mode, long now) throws Exception {
        if (mode == Mode.OFF && !scene.any()) {
            stop();
            return false;
        }
        int[] f = scene.any() ? core.frame() : null;
        boolean fresh = false;
        if (f != null && f[2] != seq) {
            seq = f[2];
            frameAt = now - f[3];
            sceneWant = scene.frame(f[0], f[1], frameAt);
            fresh = true;
        } else if (frameAt != Long.MIN_VALUE && now - frameAt > NO_FRAME_MS) {
            sceneWant = false;
        }
        if (mode != Mode.OFF && now - modelAt >= MODEL_MS) {
            modelAt = now;
            int lv = f != null ? f[1] : core.level();
            if (lv >= 0) {
                float p = Math.min(255, lv) / 255f;
                modelWant = mode == Mode.CUT ? model.cut(p, backS()) : model.dark(p, darkLine());
            } else {
                modelWant = false;
            }
        } else if (mode == Mode.OFF) {
            modelWant = false;
        }
        boolean want = sceneWant || modelWant;
        if (want) {
            if (!off || now - renewAt >= RENEW_MS) {
                boolean was = off;
                off = core.dbleOff();
                renewAt = now;
                if (off && !was && fresh && scene.cut()) reactMs = now - frameAt;
            }
        } else if (off) {
            stop();
        }
        return off;
    }

    /** The user's "DBLE back on after" (frames) and "Dark scene below" (0..255), each clamped to his range. */
    void set(int backFrames, int darkBelow) {
        this.backFrames = Math.max(BACK_MIN, Math.min(BACK_MAX, backFrames));
        this.darkBelow = Math.max(DARK_MIN, Math.min(DARK_MAX, darkBelow));
    }

    /** The cut window in seconds: the back frames at the signal's frame time (a 24 fps film when unknown). */
    float backS() { return backFrames * scene.frameMs / 1000f; }

    /** The dark line on the model's 0..1 scale. */
    float darkLine() { return darkBelow / 255f; }

    /** Ms from the cut frame's capture to DBLE off sent, for the last cut that took DBLE off; -1 none yet. */
    long reactMs() { return reactMs; }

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
        boolean want = mode == Mode.CUT ? model.cut(p, backS()) : model.dark(p, darkLine());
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
