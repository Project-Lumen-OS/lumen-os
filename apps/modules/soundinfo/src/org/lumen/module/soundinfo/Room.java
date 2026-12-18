// SPDX-License-Identifier: MIT
// Copyright (c) 2026 Basswaves
// Ported to Java from Skrin's src/player/objectWindow.ts (Copyright (c) 2026 Basswaves, MIT License; see
// assets/licenses/NOTICE): the room seen from behind the seat, the dot size by gain, trails and cuts, the 7.1.4 speakers for scale.
// Changes: Java, the drawing into an 8-bit alpha image for Lumen Core's overlay card instead of SVG.
package org.lumen.module.soundinfo;

import java.util.ArrayList;
import java.util.List;

import org.lumen.scopes.Plot;

/**
 * The room drawing of the card: a home cinema seen by an eye behind and above the seat, the speakers of a 7.1.4 room
 * as small squares for scale only (the positions in the file are places in a room, not anyone's speakers), the bed
 * channels as squares that fill while they sound, each moving object as a dot sized by its gain from the mix data,
 * with a fading trail while it moves.
 */
final class Room {
    /** The room's height against its width and depth (both 2): a home cinema's proportions. */
    static final float HEIGHT = 0.9f;
    /** How far back an object must have stood still to be drawn as a ring; how much of the past a trail shows. */
    static final double STILL_AFTER = 3, TRAIL_SECONDS = 1;
    private static final double TRAIL_POINTS_PER_SECOND = 8;
    /** A change smaller than this is no movement; a step larger than this between two updates is a cut. */
    static final float MOVED = 0.002f, JUMP = 0.5f;
    /** The card's room image. */
    static final int W = 240, H = 150;
    static final String[] REFERENCE_NAMES = {"L", "C", "R", "Ls", "Rs", "Lrs", "Rrs", "Ltf", "Rtf", "Ltr", "Rtr"};
    static final float[][] REFERENCE = {{-1, 1, 0}, {0, 1, 0}, {1, 1, 0}, {-1, 0, 0}, {1, 0, 0}, {-1, -1, 0},
            {1, -1, 0}, {-0.5f, 0.5f, 1}, {0.5f, 0.5f, 1}, {-0.5f, -0.5f, 1}, {0.5f, -0.5f, 1}};

    private Room() {}

    /** A point of the room as {x, y, scale} on a w x h drawing (x -1 left .. 1 right, y -1 back .. 1 front, z up). */
    static float[] project(float x, float y, float z, int w, int h) {
        double[] p = {x, z * HEIGHT, y};
        double[] eye = {0.85, 1.75, -3.3};
        double[] at = {0, 0.3, 0.15};
        double[] forward = norm(sub(at, eye));
        double[] right = norm(cross(new double[] {0, 1, 0}, forward));
        double[] up = cross(forward, right);
        double[] rel = sub(p, eye);
        double depth = dot(rel, forward);
        double middle = dot(sub(new double[] {0, HEIGHT / 2, 0}, eye), forward);
        double focal = 1.55 * Math.min(w, h * 1.6);
        return new float[] {(float) (w / 2.0 + dot(rel, right) * focal / depth),
                (float) (h / 2.0 - dot(rel, up) * focal / depth), (float) (middle / depth)};
    }

    /** A dot's radius: about a third of full size at the quietest, full size at 0 dB and above. */
    static float dotRadius(float gainDb, float full) {
        double linear = Math.min(1, Math.pow(10, gainDb / 20.0));
        return (float) (full * (0.35 + 0.65 * linear));
    }

    /** Where a bed label of OAMD stands in the drawing (the LFE on the floor a little in from the front corner). */
    static float[] bedPlace(int label) {
        float[] p = Oamd.PLACES[label];
        return p[2] < 0 ? new float[] {p[0] * 0.85f, p[1] * 0.85f, 0} : p.clone();
    }

    /** Places of named channels (PCM): by the OAMD label of the same name, else in front. */
    static float[] place(String name) {
        for (int i = 0; i < Oamd.LABELS.length; i++) if (Oamd.LABELS[i].equals(name)) return bedPlace(i);
        return new float[] {0, 1, 0};
    }

    static float[][] places(String[] names) {
        float[][] p = new float[names.length][];
        for (int i = 0; i < names.length; i++) p[i] = place(names[i]);
        return p;
    }

    /** One object's recent motion: whether it moved in the last STILL_AFTER s, and its trail (oldest first). */
    static final class Motion {
        final boolean moving;
        final List<float[]> trail;

        Motion(boolean moving, List<float[]> trail) {
            this.moving = moving;
            this.trail = trail;
        }
    }

    /**
     * Each object's motion at moment {@code index}, from the stretch already read: walked back update by update, it
     * stops at a cut (a jump or the object silent), so a trail never crosses the room; a silent object is still.
     */
    static Motion[] motionAt(List<Window.Moment> moments, int index) {
        if (index < 0 || index >= moments.size()) return new Motion[0];
        Window.Moment now = moments.get(index);
        Motion[] out = new Motion[now.objects.length];
        for (int i = 0; i < out.length; i++) {
            float[] p = now.objects[i];
            if (p == null) {
                out[i] = new Motion(false, new ArrayList<>());
                continue;
            }
            boolean moving = false;
            List<float[]> back = new ArrayList<>();
            back.add(new float[] {p[0], p[1], p[2]});
            double next = now.t - 1 / TRAIL_POINTS_PER_SECOND;
            float[] later = p;
            for (int k = index - 1; k >= 0; k--) {
                Window.Moment m = moments.get(k);
                float[] q = i < m.objects.length ? m.objects[i] : null;
                if (q == null || m.t < now.t - Math.max(STILL_AFTER, TRAIL_SECONDS)) break;
                float d = step(q, later);
                if (d > JUMP) break;
                if (d > MOVED && m.t >= now.t - STILL_AFTER) moving = true;
                if (m.t >= now.t - TRAIL_SECONDS && m.t <= next) {
                    back.add(new float[] {q[0], q[1], q[2]});
                    next = m.t - 1 / TRAIL_POINTS_PER_SECOND;
                }
                later = q;
            }
            java.util.Collections.reverse(back);
            out[i] = new Motion(moving, moving ? back : new ArrayList<>());
        }
        return out;
    }

    private static float step(float[] a, float[] b) {
        return Math.max(Math.abs(a[0] - b[0]), Math.max(Math.abs(a[1] - b[1]), Math.abs(a[2] - b[2])));
    }

    /** Alphas of the drawing: the room's lines, the silent channels (the sounding ones and the objects are full). */
    static final int FAINT = 60, DIM = 110;

    /**
     * The room as an alpha8 image (W x H): faint walls, the 7.1.4 squares, the bed channels (filled while sounding),
     * the objects (dots, rings while standing still) and their trails.
     */
    static Plot draw(Window w, Window.Moment m, Motion[] motion) {
        Plot r = new Plot(W, H);
        float[][] floor = {{-1, -1, 0}, {1, -1, 0}, {1, 1, 0}, {-1, 1, 0}};
        for (int i = 0; i < 4; i++) {
            float[] a = floor[i], b = floor[(i + 1) % 4];
            line(r, a, b, FAINT);
            line(r, new float[] {a[0], a[1], 1}, new float[] {b[0], b[1], 1}, FAINT);
            line(r, a, new float[] {a[0], a[1], 1}, FAINT);
        }
        for (float[] s : REFERENCE) {
            float[] p = project(s[0], s[1], s[2], W, H);
            r.square(p[0], p[1], 2.5f * p[2], FAINT, false);
        }
        for (int c = 0; c < w.channels.length && c < w.places.length; c++) {
            float[] at = w.places[c];
            float[] p = project(at[0], at[1], at[2], W, H);
            boolean on = m != null && c < m.levels.length && m.levels[c] > -Levels.RANGE_DB;
            r.square(p[0], p[1], 3.5f * p[2], on ? Plot.FULL : DIM, on);
        }
        if (m != null) {
            for (int i = 0; i < m.objects.length; i++) {
                float[] o = m.objects[i];
                if (o == null) continue;
                Motion mo = i < motion.length ? motion[i] : null;
                if (mo != null && mo.trail.size() > 1) {
                    for (int k = 1; k < mo.trail.size(); k++) {
                        int a = DIM + (Plot.FULL - DIM) * k / mo.trail.size() / 2;
                        line(r, mo.trail.get(k - 1), mo.trail.get(k), a);
                    }
                }
                float[] p = project(o[0], o[1], Math.max(0, o[2]), W, H);
                float radius = dotRadius(o[3], 6f) * p[2];
                if (mo != null && !mo.moving) r.ring(p[0], p[1], radius, Plot.FULL);
                else r.disc(p[0], p[1], radius, Plot.FULL);
            }
        }
        return r;
    }

    private static void line(Plot r, float[] a, float[] b, int alpha) {
        float[] p = project(a[0], a[1], a[2], W, H), q = project(b[0], b[1], b[2], W, H);
        r.line(p[0], p[1], q[0], q[1], alpha);
    }

    private static double[] sub(double[] a, double[] b) { return new double[] {a[0] - b[0], a[1] - b[1], a[2] - b[2]}; }

    private static double dot(double[] a, double[] b) { return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]; }

    private static double[] cross(double[] a, double[] b) {
        return new double[] {a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    private static double[] norm(double[] a) {
        double l = Math.sqrt(dot(a, a));
        return new double[] {a[0] / l, a[1] / l, a[2] / l};
    }
}
