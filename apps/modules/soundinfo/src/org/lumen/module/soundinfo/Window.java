// SPDX-License-Identifier: MIT
// Copyright (c) 2026 Basswaves
// Derived from Skrin (https://github.com/basswaves/skrin, Copyright (c) 2026 Basswaves, MIT License; see
// assets/licenses/NOTICE): the window of a track read ahead of the playhead, its refill rule and its moment lookup,
// from src/player/objectWindow.ts. Changes: Java; the track's facts (codec, layout, rate, bit rate) and the levels
// per channel are added for the Sound info module.
package org.lumen.module.soundinfo;

import java.util.ArrayList;
import java.util.List;

/**
 * A stretch of a track read ahead of the playhead (Skrin's ObjectWindow, MIT): what the track is, its channels
 * (the bed's or the PCM's), and the moments new positions or levels arrived, in time order.
 */
final class Window {
    /** How much is read at once, and how close to its end the playhead gets before the next read. */
    static final double SECONDS = 10, REFILL_BEFORE = 4, BACK = 0.5;

    enum Codec { TRUEHD, EAC3, AC3, DTS, PCM, OTHER }

    /** One moment: its time, the moving objects ({x, y, z, gain dB} or null) and a level per channel in dB. */
    static final class Moment {
        final double t;
        final float[][] objects;
        final float[] levels;

        Moment(double t, float[][] objects, float[] levels) {
            this.t = t;
            this.objects = objects;
            this.levels = levels;
        }
    }

    final double from, to;
    Codec codec = Codec.OTHER;
    /** The codec id as the file names it, for the other codecs. */
    String codecId = "";
    /** Objects ride along (TrueHD Atmos, E-AC-3 JOC), by the stream's own flag. */
    boolean objects;
    /** "7.1", "5.1.2"; empty when unknown. */
    String layout = "";
    int rate;
    long bitrate;
    /** TrueHD gives its peak rate, the others their rate. */
    boolean peakRate;
    Dts.Kind dts;
    /** The channels the levels belong to: names and places in the room. */
    String[] channels = new String[0];
    float[][] places = new float[0][];
    /** The levels are measured from the samples (PCM), not taken from the mix data (Atmos). */
    boolean measured;
    /** The most moving objects any moment had. */
    int maxObjects;
    final List<Moment> moments = new ArrayList<>();

    Window(double from, double to) {
        this.from = from;
        this.to = to;
    }

    /** Whether the stretch in hand no longer covers the playhead well enough. */
    static boolean needsRead(Window have, double t) {
        return have == null || t < have.from - BACK || t > have.to - REFILL_BEFORE;
    }

    /** The index of the last moment at or before {@code t}; -1 before the first. */
    int indexAt(double t) {
        int lo = 0, hi = moments.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (moments.get(mid).t <= t) lo = mid + 1;
            else hi = mid;
        }
        return lo - 1;
    }

    /** Objects that sound in a moment. */
    static int sounding(Moment m) {
        int n = 0;
        if (m != null) for (float[] o : m.objects) if (o != null) n++;
        return n;
    }
}
