// SPDX-License-Identifier: GPL-3.0-only
// ClipGuard by FenceMan (AVS Forum; github.com/peterbiancardi-fenceman/ClipGuard-Media-Player). This module is a port of
// the DBLE model of ClipGuard (unplugged-VideoRenderer Source/ClipGuard.h, branch clipguard-media-player) for Lumen OS,
// used with his permission under the GNU General Public License version 3 (LICENSE and NOTICE in this folder).
package org.lumen.module.clipguard;

/**
 * The module's loop without Android: every new frame Lumen Core captured (its numbers, never the picture), ClipGuard's
 * DBLE model and his scene rules, and DBLE off or back through Core. Off is renewed while wanted (Core keeps it as a
 * lease of this module that ends by itself when the module stops calling); back is sent once when the rules let go, and
 * at {@link #stop}. It switches DBLE only: the picture itself is the projector's.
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

        /**
         * The screen's one switch (1.4): on = the rule picked under Rules and values ({@code rule}; FenceMan's
         * highlight rule when none was picked), with his default values; off = nothing runs.
         */
        static Mode switched(boolean on, Mode rule) {
            if (!on) return OFF;
            return rule == DARK ? DARK : CUT;
        }
    }

    /** One frame Core captured: APL and peak 0..255, the near-white pixels of the area counted, its number and age. */
    static final class Frame {
        final int mean, peak, white, area;
        final long seq;
        final int ageMs;

        Frame(int mean, int peak, int white, int area, long seq, int ageMs) {
            this.mean = mean;
            this.peak = peak;
            this.white = white;
            this.area = area;
            this.seq = seq;
            this.ageMs = ageMs;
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
         * The first frame Core captured after frame {@code after} (level 2 Core, frames.stats; a Core with the one capture
         * thread waits for it, an older one answers its latest at once); null when there is none or Core is level 1.
         */
        default Frame frame(long after) throws Exception { return null; }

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

    /** The model's time step between two frames is taken as their real distance, within these bounds (s). */
    static final float DT_MIN = 0.01f, DT_MAX = 0.25f;
    /** While off, the lease is renewed this often (Core's lease is 3 s); a busy answer is asked again after this. */
    static final long RENEW_MS = 1000L;
    /** No new frame for this long: the rules let go. */
    static final long NO_FRAME_MS = 1000L;

    private final Core core;
    private final DbleModel model;
    private final SceneRules scene;
    private boolean off, fresh;
    private int misses;
    private long seq = -1, frameAt = Long.MIN_VALUE, renewAt, busyUntil = Long.MIN_VALUE;
    private Frame last;
    private boolean sceneWant, modelWant;
    private long reactMs = -1;
    private final float dt0;

    Guard(Core core, boolean lowDble, float dt) { this(core, lowDble, dt, new SceneRules()); }

    Guard(Core core, boolean lowDble, float dt, SceneRules scene) {
        this.core = core;
        this.model = new DbleModel(lowDble, dt);
        this.scene = scene;
        this.dt0 = dt;
    }

    /**
     * The signal's refresh now (Hz, 0 unknown), read again every second: the cut windows count frames of THIS signal (a
     * 24p film after the menu's 60 Hz: 32 frames = 1.33 s, not 0.53 s).
     */
    void signal(float hz) { scene.frameMs = SceneRules.frameMs(hz); }

    /** The projector's DBLE strength from Core ("low", "high", "" unknown: High, his first measured mode). */
    void strength(String level) { model.low("low".equals(level)); }

    boolean lowDble() { return model.low(); }

    /**
     * One pass of the per-frame loop at {@code now} ms: the first frame Core captured after the last one (Core waits for
     * it) goes through the scene rules and, in MODE, the model at the frame's real time step; DBLE off while either
     * wants it (the lease renewed every {@link #RENEW_MS}), back once neither does. True while off.
     */
    boolean tick(Mode mode, long now) throws Exception {
        if (mode == Mode.OFF && !scene.any()) {
            stop();
            return false;
        }
        Frame f = core.frame(seq);
        fresh = f != null && f.seq != seq;
        if (fresh) {
            long at = now - f.ageMs;
            if (last != null && frameAt != Long.MIN_VALUE) {
                model.dt(Math.max(DT_MIN, Math.min(DT_MAX, (at - frameAt) / 1000f)));
            }
            seq = f.seq;
            frameAt = at;
            last = f;
            sceneWant = scene.any() && scene.frame(f.mean, f.peak, frameAt);
            if (mode != Mode.OFF) {
                float p = model.level(f.peak, f.white, f.area);
                modelWant = mode == Mode.CUT ? model.cut(p, backS()) : model.dark(p, darkLine());
            }
        } else if (frameAt != Long.MIN_VALUE && now - frameAt > NO_FRAME_MS) {
            sceneWant = false;
            modelWant = false;
            last = null;
        }
        if (mode == Mode.OFF) modelWant = false;
        if (!scene.any()) sceneWant = false;
        boolean want = sceneWant || modelWant;
        if (want) {
            if ((!off && now >= busyUntil) || (off && now - renewAt >= RENEW_MS)) {
                boolean was = off;
                off = core.dbleOff();
                renewAt = now;
                busyUntil = off ? Long.MIN_VALUE : now + RENEW_MS;    // busy: another option holds DBLE, ask later
                if (off && !was && fresh && scene.cut()) reactMs = now - frameAt;
            }
        } else {
            busyUntil = Long.MIN_VALUE;
            if (off) stop();
        }
        return off;
    }

    /** The last {@link #tick} got a new frame (else the caller waits a little before the next). */
    boolean fresh() { return fresh; }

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

    /** One tick in mode MODE on a level 1 Core (no frames, the level alone, 12 a second); true while off. */
    boolean step(Mode mode) throws Exception {
        if (mode == Mode.OFF) {
            stop();
            return false;
        }
        model.dt(dt0);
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
