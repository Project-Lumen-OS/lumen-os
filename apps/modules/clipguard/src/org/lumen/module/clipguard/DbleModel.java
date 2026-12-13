// SPDX-License-Identifier: GPL-3.0-only
// ClipGuard by FenceMan (AVS Forum; github.com/peterbiancardi-fenceman/ClipGuard-Media-Player). This module is a port of
// the DBLE model of ClipGuard (unplugged-VideoRenderer Source/ClipGuard.h, branch clipguard-media-player) for Lumen OS,
// used with his permission under the GNU General Public License version 3 (LICENSE and NOTICE in this folder).
package org.lumen.module.clipguard;

/**
 * The DBLE model of ClipGuard (FenceMan's measurements of a TITAN Noir Max, firmware V1.3.38, ClipGuard.h 2.46.0 ..
 * 2.60.0): what the projector's dynamic black does with the laser, from the level of the brightest 0.05 % of the
 * picture, and the two rules of ClipGuard that act on DBLE itself instead of on the pixels (the only lever a projector's
 * own HDMI and app picture gives: its video plane is not ours to change):
 * <ul>
 * <li>"DBLE off at cuts" (ClipGuard 1.11.0, EarlyStep): when a frame needs {@link #GAP} more laser than DBLE will have
 *     ready, DBLE goes off for a while (the laser full, nothing clipped), then back;</li>
 * <li>"DBLE only in dark scenes" (1.12.0): DBLE goes off once the level has stayed at or above the dark line for
 *     {@link #DARK_OFF_S}, and on again once it has stayed below it for {@link #DARK_ON_S}.</li>
 * </ul>
 * The level DBLE goes by ({@link #level(int, int, int)}): the brightest 0.05 % of the picture by the brightest channel,
 * lifted by a tiny near-white light (ClipGuard 2.49.0, his diffuser clip test of 2026-11-18: a 0.03 % white light at 255
 * read 88 % of Off, at 224 it was clipped, red and orange at 255 were not counted; FenceMan on AVS Forum, Lumen OS
 * thread post 65099481: "DBLE also counts a tiny near-pure-white light (code 250+), which holds the laser higher"):
 * near-white, not warm pixels at 250 or more adding up to {@link #WHITE_AREA} of the picture lift the level to
 * {@link #WHITE_P_HIGH} (High, laser about 88 %) or {@link #WHITE_P_LOW} (Low: not clipped at all).
 * Plain Java, one call per frame the module reads ({@code dt} seconds apart, {@link #dt} when that changes); his model
 * counts 24 frames a second, the time constants here are his in seconds. High or Low follows the projector's own DBLE
 * strength ({@link #low(boolean)}, Lumen Core's dble_level).
 */
final class DbleModel {
    /** The laser DBLE aims for follows the level with this exponent (High) / (Low). */
    static final float GAMMA_HIGH = 2.15f, GAMMA_LOW = 1.08f;
    /** The laser with nothing counted (High) / (Low). */
    static final float FLOOR_HIGH = 0.23f, FLOOR_LOW = 0.235f;
    /** Seconds for the laser to climb to full (High) / (Low), and to come down to a new level (both). */
    static final float RISE_HIGH = 1.3f, RISE_LOW = 2.6f, FALL = 2.3f;
    /** A frame that needs this much more laser than DBLE has ready starts a DBLE-off window. */
    static final float GAP = 0.10f;
    /** The level follows the picture: a jump over JUMP at once, wobbles under HOLD ignored, else RATE a frame at 24/s. */
    static final float JUMP = 0.15f, HOLD = 0.03f, RATE = 0.15f;
    static final float FRAME = 1f / 24f;
    /** The dark-scene rule's waits. */
    static final float DARK_OFF_S = 3f, DARK_ON_S = 1f;
    /**
     * The near-white light DBLE counts (ClipGuard.h 2.49.0 kDbleWhiteArea 0.0002 of the picture, kDbleWhiteP 0.94 on
     * High; DbleWhiteP() 1.0 on Low, 2.60.0); "near white" (code 250 or more, not warm) is counted by Lumen Core.
     */
    static final float WHITE_AREA = 0.0002f, WHITE_P_HIGH = 0.94f, WHITE_P_LOW = 1.0f;

    private boolean low;
    private float dt, rate;
    private float level = 1f, laser = 1f, laser0 = 1f, t, dur, fall0 = 1f;
    private boolean have, rising, falling;
    private float window;
    private boolean darkOff;
    private float darkRun;

    DbleModel(boolean low, float dt) {
        this.low = low;
        dt(dt);
    }

    /** The time between two calls from now on, in seconds. */
    void dt(float seconds) {
        if (seconds == dt) return;
        dt = seconds;
        rate = (float) (1 - Math.pow(1 - RATE, dt / FRAME));
    }

    /** The projector's DBLE strength: Low (true) or High. */
    void low(boolean l) { low = l; }

    boolean low() { return low; }

    /**
     * The level DBLE goes by for one frame (0..1): its peak (the brightest 0.05 % by the brightest channel, 0..255),
     * lifted when its near-white, not warm pixels ({@code white} of {@code area}) reach {@link #WHITE_AREA}.
     */
    float level(int peak, int white, int area) {
        float p = Math.max(0, Math.min(255, peak)) / 255f;
        if (area > 0 && white >= WHITE_AREA * area) p = Math.max(p, low ? WHITE_P_LOW : WHITE_P_HIGH);
        return p;
    }

    /** The laser DBLE settles at for a level (0..1). */
    float target(float p) {
        float v = (float) Math.pow(Math.max(p, 0f), low ? GAMMA_LOW : GAMMA_HIGH);
        return Math.max(low ? FLOOR_LOW : FLOOR_HIGH, Math.min(1f, v));
    }

    /** The laser's climb from its start (0) to full (1), u = time / rise time (his measured shape). */
    static float shape(float u) {
        final float[] tu = {0f, 0.12f, 0.375f, 0.625f, 0.875f, 1f};
        final float[] ts = {0f, 0f, 0.27f, 0.59f, 0.95f, 1f};
        if (u <= 0f) return 0f;
        for (int i = 1; i < tu.length; i++) {
            if (u <= tu[i]) return ts[i - 1] + (ts[i] - ts[i - 1]) * (u - tu[i - 1]) / (tu[i] - tu[i - 1]);
        }
        return 1f;
    }

    /** The smoothed level DBLE goes by (0..1). */
    float level() { return level; }

    /** The modelled laser now (0..1, 1 = full). */
    float laser() { return laser; }

    private void follow(float p) {
        if (!have || Math.abs(p - level) > JUMP) level = p;
        else if (Math.abs(p - level) > HOLD) level += rate * (p - level);
        have = true;
    }

    /**
     * "DBLE off at cuts": one frame of level {@code p} (0..1); true while DBLE should be off (the window a frame that
     * needs the laser opened, {@code backS} seconds long). Inside the window the laser counts as full.
     */
    boolean cut(float p, float backS) {
        follow(p);
        float tgt = target(level);
        boolean hold = false;
        if (window > 0f) {
            window -= dt;
            hold = true;
        } else if (tgt - laser >= GAP) {
            window = Math.max(backS - dt, 0f);
            hold = true;
        }
        if (hold) {
            laser = 1f;
            rising = false;
            falling = false;
        } else if (tgt < laser - 0.001f) {
            rising = false;
            if (!falling) {
                falling = true;
                fall0 = laser;
            }
            float r = Math.max(0.02f, (fall0 - tgt) / FALL);
            laser = Math.max(tgt, laser - r * dt);
        } else if (tgt > laser + 0.001f) {
            falling = false;
            if (!rising) {
                rising = true;
                laser0 = laser;
                t = 0f;
                float a = (1f - laser0) / 0.75f;
                dur = Math.max(0.1f, (low ? RISE_LOW : RISE_HIGH) * a * a);
            }
            t += dt;
            laser = Math.min(tgt, laser0 + (1f - laser0) * shape(t / dur));
            if (laser >= tgt - 0.001f) rising = false;
        } else {
            rising = false;
            falling = false;
        }
        return hold;
    }

    /**
     * "DBLE only in dark scenes": one frame of level {@code p} (0..1) against the dark line {@code below} (0..1); true
     * while DBLE should be off (the scene has been bright long enough).
     */
    boolean dark(float p, float below) {
        follow(p);
        boolean isDark = level < below;
        if (isDark == darkOff) {                  // the picture is on the other side of the line from DBLE's state
            darkRun += dt;
            if (darkRun >= (isDark ? DARK_ON_S : DARK_OFF_S) - 1e-4f) {
                darkOff = !isDark;
                darkRun = 0f;
            }
        } else {
            darkRun = 0f;
        }
        return darkOff;
    }
}
