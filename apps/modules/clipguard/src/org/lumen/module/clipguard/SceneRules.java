// SPDX-License-Identifier: GPL-3.0-only
// ClipGuard by FenceMan (AVS Forum; github.com/peterbiancardi-fenceman/ClipGuard-Media-Player): the two DBLE rules of his
// HTPC (AVS Forum post 65088479, TITAN Noir Max) for Lumen OS, used with his permission under the GNU GPL version 3.
package org.lumen.module.clipguard;

/**
 * FenceMan's two DBLE rules from his HTPC, on the frames the projector itself shows. His PC buffers frames and switches
 * DBLE before a cut reaches the screen; a projector on HDMI cannot look ahead without adding input lag, so here both rules
 * act on the frame just captured (Lumen Core's frames.stats: APL and the brightest 0.05 %, one frame at a time):
 * <ul>
 * <li>Bright scene gate: DBLE off while the scene is not dark (his "205 or more": the measured value at or above
 *     {@link #level}), back once it has stayed under {@code level - }{@link #HYST} for {@link #BACK_MS}. The value is the
 *     peak (the brightest 0.05 %, what DBLE itself counts) or the APL ({@link #measure}).</li>
 * <li>Hold at cuts: a dark-to-bright jump from one captured frame to the next (peak up by {@link #JUMP_PEAK} or APL up
 *     by {@link #JUMP_APL}) takes DBLE off on that frame and holds it {@link #holdFrames} frames of the signal, then
 *     lets go. Without look-ahead the first bright frame has already been shown under DBLE's dim laser when the rule
 *     sees it: the hold removes the rest of DBLE's slow climb (about 0.8 s of clipped highlights), not that first frame.</li>
 * </ul>
 * Plain Java on numbers; one call per new captured frame, its capture time in ms. Both rules off by default.
 */
final class SceneRules {
    /** What the gate compares with its level. */
    enum Measure {
        PEAK("peak"), APL("apl");

        final String token;

        Measure(String token) { this.token = token; }

        static Measure of(String t) {
            for (Measure m : values()) if (m.token.equals(t)) return m;
            return PEAK;
        }
    }

    /**
     * The gate's level, its hysteresis and the wait under it before DBLE comes back. The level is his current "Dark scene
     * below" (ClipGuard Media Player 1.14.0: 120 on the brightest 0.05 %, 5..250 in steps of 5; his HTPC post said 205).
     */
    static final int LEVEL = 120, LEVEL_MIN = 5, LEVEL_MAX = 250, LEVEL_STEP = 5, HYST = 16;
    static final long BACK_MS = 1000L;
    /** A dark-to-bright cut: the peak up by this much from one captured frame to the next, or the APL up by this much. */
    static final int JUMP_PEAK = 64, JUMP_APL = 32;
    /**
     * Frames DBLE stays off after a cut: his current "DBLE back on after" (32 frames, 1.3 s at 24p, the time DBLE takes
     * to bring the laser up; 0..72; his HTPC post said about 10).
     */
    static final int HOLD_FRAMES = 32, HOLD_MIN = 0, HOLD_MAX = 72;
    /** Captured frames further apart than this are not compared (a source change, a stall). */
    static final long GAP_MS = 500L;

    boolean gateOn, holdOn;
    int level = LEVEL, holdFrames = HOLD_FRAMES;
    Measure measure = Measure.PEAK;
    /** Ms per frame of the signal (Core's signal refresh; a 24 fps film when unknown). */
    float frameMs = 1000f / 24f;

    /** Ms per frame of a signal of {@code hz} (Core's signal.info rate_centi / 100): a 24 fps film when unknown. */
    static float frameMs(float hz) { return hz >= 23f ? 1000f / hz : 1000f / 24f; }

    private int prevApl = -1, prevPeak = -1;
    private long prevAt;
    private double holdUntil = Double.NEGATIVE_INFINITY;
    private boolean gated, cut;
    private long underSince = -1;

    boolean any() { return gateOn || holdOn; }

    /** True when the last frame given was a dark-to-bright cut that started a hold. */
    boolean cut() { return cut; }

    /** One captured frame (APL and peak 0..255, its capture time in ms); true while these rules want DBLE off. */
    boolean frame(int apl, int peak, long at) {
        boolean jump = prevPeak >= 0 && at - prevAt <= GAP_MS
                && (peak - prevPeak >= JUMP_PEAK || apl - prevApl >= JUMP_APL);
        prevApl = apl;
        prevPeak = peak;
        prevAt = at;
        cut = holdOn && jump;
        if (cut) holdUntil = at + (holdFrames - 0.5) * frameMs;        // N frames: the cut frame and N-1 after it
        boolean hold = holdOn && at <= holdUntil;
        if (!gateOn) {
            gated = false;
            underSince = -1;
        } else {
            int v = measure == Measure.PEAK ? peak : apl;
            if (v >= level) {
                gated = true;
                underSince = -1;
            } else if (gated && v < level - HYST) {
                if (underSince < 0) underSince = at;
                if (at - underSince >= BACK_MS) {
                    gated = false;
                    underSince = -1;
                }
            } else {
                underSince = -1;
            }
        }
        return hold || gated;
    }
}
