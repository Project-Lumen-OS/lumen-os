// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.sky;

/**
 * What moves in the sky and where it is at the second {@code t} (plain Java, design px of the 1920x1080 frame): stars, clouds, glints on the
 * water, birds, fog, fireflies, rain and snow. {@link #place} puts them where the scene has them, always the same for the same scene.
 * The motion is the one of the prototype D_Live: every particle has a period and a phase of its own.
 */
final class SkyMotion {
    static final int STARS = 80, GLINTS = 16, DROPS = 140, FLAKES = 110, FLIES = 22, BIRDS = 5, FOGS = 3, CLOUDS = 5;
    /** A flock crosses the sky in {@link #BIRD_CROSS} seconds, once in {@link #BIRD_PERIOD}. */
    static final float BIRD_PERIOD = 200, BIRD_CROSS = 70;
    private static final float[] BIRD_DX = {0, 38, -30, 72, -62}, BIRD_DY = {0, 18, 22, 34, 40};
    private static final float[] FLY_X = {0, 18, -14, 0}, FLY_Y = {0, -22, -8, 0};

    final float[] starX = new float[STARS], starY = new float[STARS], starR = new float[STARS];
    final float[] cloudY = new float[CLOUDS];
    final float[] glintDx = new float[GLINTS], glintW = new float[GLINTS];
    final float[] flakeR = new float[FLAKES], flakeA = new float[FLAKES];
    private final float[] starP = new float[STARS], starPh = new float[STARS];
    private final float[] cloudP = new float[CLOUDS], cloudPh = new float[CLOUDS];
    private final float[] glintP = new float[GLINTS], glintPh = new float[GLINTS];
    private final float[] dropX0 = new float[DROPS], dropP = new float[DROPS], dropPh = new float[DROPS];
    private final float[] flakeX0 = new float[FLAKES], flakeP = new float[FLAKES], flakePh = new float[FLAKES], swayP = new float[FLAKES],
            swayPh = new float[FLAKES];
    private final float[] flyX0 = new float[FLIES], flyY0 = new float[FLIES], flyP = new float[FLIES], flyPh = new float[FLIES],
            pulseP = new float[FLIES], pulsePh = new float[FLIES];
    private final float[] fogP = new float[FOGS], fogPh = new float[FOGS];

    /** Puts everything where the scene of {@code k} has it. */
    void place(SkyLook k) {
        Rnd r = new Rnd(11 + k.scene * 7);
        for (int i = 0; i < STARS; i++) {
            starX[i] = r.next() * 1920;
            starY[i] = r.next() * (k.horizon - 120);
            starR[i] = r.next() < 0.15f ? 1.5f : 1f;
            starP[i] = 2 + r.next() * 4;
            starPh[i] = r.next() * starP[i];
        }
        for (int i = 0; i < CLOUDS; i++) {
            cloudY[i] = 30 + r.next() * (k.horizon - 330);
            cloudP[i] = 160 + r.next() * 120;
            cloudPh[i] = r.next() * cloudP[i];
        }
        for (int i = 0; i < GLINTS; i++) {
            glintW[i] = 26 + i * 12 + r.next() * 26;
            glintDx[i] = -glintW[i] / 2 + (r.next() - 0.5f) * 36;
            glintP[i] = 1.6f + r.next() * 2.2f;
            glintPh[i] = r.next() * glintP[i];
        }
        for (int i = 0; i < DROPS; i++) {
            dropX0[i] = r.next() * 2160;
            dropP[i] = 0.6f + r.next() * 0.5f;
            dropPh[i] = r.next() * dropP[i];
        }
        for (int i = 0; i < FLAKES; i++) {
            flakeX0[i] = r.next() * 1920;
            flakeR[i] = (3 + r.next() * 6) / 2;
            flakeA[i] = 0.55f + r.next() * 0.45f;
            flakeP[i] = 9 + r.next() * 9;
            flakePh[i] = r.next() * flakeP[i];
            swayP[i] = 3 + r.next() * 3;
            swayPh[i] = r.next() * swayP[i];
        }
        for (int i = 0; i < FLIES; i++) {
            flyX0[i] = r.next() * 1920;
            flyY0[i] = 820 + r.next() * 220;
            flyP[i] = 6 + r.next() * 6;
            flyPh[i] = r.next() * flyP[i];
            pulseP[i] = 2 + r.next() * 3;
            pulsePh[i] = r.next() * pulseP[i];
        }
        for (int i = 0; i < FOGS; i++) {
            fogP[i] = 30 + r.next() * 20;
            fogPh[i] = r.next() * fogP[i];
        }
    }

    /** Frames per second that what is seen of {@code k} needs; 0 = nothing moves. */
    static int fps(SkyLook k, double t) {
        if (k.precip != 0) return 30;
        if (k.flies || (k.birds && birdsFly(t))) return 20;
        if (k.glintN > 0) return 15;
        if (k.cloudN > 0 || k.fogN > 0 || k.starA > 0.01f) return 12;
        if (mastsLit(k)) return 8;
        return 0;
    }

    /** A star twinkles: 0.2 .. 1 over 2..6 s. */
    float star(int i, double t) { return 0.2f + 0.8f * wave(t, starP[i], starPh[i]); }

    /** Clouds drift across in 160..280 s. */
    float cloudX(int i, double t) { return -820 + 3020 * cyc(t, cloudP[i], cloudPh[i]); }

    /** A glint on the water: 0.08 .. 0.85. */
    float glint(int i, double t) { return 0.08f + 0.77f * wave(t, glintP[i], glintPh[i]); }

    /** A distant flock is in the sky now. */
    static boolean birdsFly(double t) { return flockAt(t) < BIRD_CROSS; }

    float birdX(int i, double t) { return 80 + BIRD_DX[i] + (-300 + 2600 * flock(t)); }

    float birdY(int i, double t, SkyLook k) { return k.horizon - 330 + BIRD_DY[i] + -120 * flock(t); }

    /** How far a bird has its wings up, 0.35 .. 1. */
    static float wing(int i, double t) { return 0.675f + 0.325f * (float) Math.cos(2 * Math.PI * cyc(t, 1.1f + (i % 3) * 0.15f, i * 0.3f)); }

    private static double flockAt(double t) { return (t + 40) % BIRD_PERIOD; }

    private static float flock(double t) { return (float) (flockAt(t) / BIRD_CROSS); }

    /** The aviation lights on the masts of the city are on: it is dark enough. */
    static boolean mastsLit(SkyLook k) { return k.scene == SkyLook.CITY && k.windows > 0.3f; }

    static float mast(double t, float phase) { return cyc(t, 1.6f, phase) < 0.2f ? 1f : 0.15f; }

    /** Fog bands sway +-60 px over 30..50 s. */
    float fogDx(int i, double t) { return -60 + 120 * wave(t, fogP[i], fogPh[i]); }

    float flyX(int i, double t) { return flyX0[i] + along(FLY_X, i, t); }

    float flyY(int i, double t) { return flyY0[i] + along(FLY_Y, i, t); }

    float flyLight(int i, double t) { return 0.15f + 0.85f * wave(t, pulseP[i], pulsePh[i]); }

    private float along(float[] path, int i, double t) {
        float p = cyc(t, flyP[i], flyPh[i]) * 3;
        int seg = Math.min(2, (int) p);
        float e = p - seg;
        return path[seg] + (path[seg + 1] - path[seg]) * (e * e * (3 - 2 * e));
    }

    float dropX(int i, double t) { return dropX0[i] - 240 * cyc(t, dropP[i], dropPh[i]); }

    float dropY(int i, double t) { return -90 + 1260 * cyc(t, dropP[i], dropPh[i]); }

    float flakeX(int i, double t) { return flakeX0[i] - 14 + 28 * wave(t, swayP[i], swayPh[i]); }

    float flakeY(int i, double t) { return -60 + 1200 * cyc(t, flakeP[i], flakePh[i]); }

    /** 0..1 position within a cycle. */
    private static float cyc(double t, float period, float phase) {
        return (float) (((t + phase) % period) / period);
    }

    /** Ease-in-out 0 -> 1 -> 0 over a cycle (the prototype's 0% / 50% / 100% keyframes). */
    private static float wave(double t, float period, float phase) {
        return 0.5f - 0.5f * (float) Math.cos(2 * Math.PI * cyc(t, period, phase));
    }
}
