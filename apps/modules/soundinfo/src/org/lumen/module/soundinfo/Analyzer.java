// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.soundinfo;

import java.io.IOException;
import java.util.List;

/** Reads one stretch of one Matroska audio track into a {@link Window}, by the track's codec. */
final class Analyzer {
    private Analyzer() {}

    static Window.Codec codecOf(String id) {
        if (id == null) return Window.Codec.OTHER;
        switch (id) {
            case "A_TRUEHD": return Window.Codec.TRUEHD;
            case "A_EAC3": return Window.Codec.EAC3;
            case "A_AC3": return Window.Codec.AC3;
            case "A_DTS": return Window.Codec.DTS;
            case "A_PCM/INT/LIT":
            case "A_PCM/INT/BIG":
            case "A_PCM/FLOAT/IEEE": return Window.Codec.PCM;
            default: return Window.Codec.OTHER;
        }
    }

    /** {@code from .. to} seconds of {@code track}. */
    static Window read(Mkv mkv, Mkv.Track track, double from, double to) throws IOException {
        Window w = new Window(from, to);
        w.codecId = track.codec;
        w.codec = codecOf(track.codec);
        switch (w.codec) {
            case TRUEHD: {
                TrueHd.Reader r = new TrueHd.Reader();
                mkv.read(track, from, to, r::push);
                TrueHd.Info i = r.info();
                if (i != null) {
                    w.objects = i.atmos;
                    w.layout = i.layout();
                    w.rate = i.rate;
                    w.bitrate = i.peakBitrate;
                    w.peakRate = true;
                }
                objects(w, r.found);
                break;
            }
            case EAC3:
            case AC3: {
                Eac3.Reader r = new Eac3.Reader();
                mkv.read(track, from, to, r::push);
                if (r.info.rate > 0) {
                    if (r.info.eac3) w.codec = Window.Codec.EAC3;
                    w.objects = r.info.joc;
                    w.layout = r.info.layout();
                    w.rate = r.info.rate;
                    w.bitrate = r.info.bitrate;
                }
                objects(w, r.found);
                break;
            }
            case DTS: {
                Dts.Info[] got = new Dts.Info[1];
                mkv.read(track, from, Math.min(to, from + 1), (t, b, f, n) -> {
                    if (got[0] == null) got[0] = Dts.read(b, f, n);
                });
                if (got[0] != null) {
                    w.dts = got[0].kind;
                    w.layout = got[0].channels > 0 ? got[0].layout() : "";
                    w.rate = got[0].rate;
                    w.bitrate = got[0].bitrate;
                }
                break;
            }
            case PCM: {
                boolean flt = track.codec.endsWith("FLOAT/IEEE");
                Pcm.Layout l = new Pcm.Layout(track.channels, track.bits, (int) Math.round(track.rate),
                        track.codec.endsWith("BIG"), flt);
                w.rate = l.rate;
                w.layout = track.channels > 0 ? track.channels + " ch" : "";
                if (!l.valid()) break;
                w.bitrate = (long) l.rate * l.frameBytes() * 8;
                w.measured = true;
                w.channels = Pcm.names(l.channels);
                w.places = Room.places(w.channels);
                Pcm.Meter m = new Pcm.Meter(l);
                mkv.read(track, from, to, m::push);
                for (double[] mo : m.moments()) {
                    float[] lv = new float[l.channels];
                    for (int c = 0; c < lv.length; c++) lv[c] = (float) mo[c + 1];
                    w.moments.add(new Window.Moment(mo[0], new float[0][], lv));
                }
                break;
            }
            default: {
                w.layout = track.channels > 0 ? track.channels + " ch" : "";
                w.rate = (int) Math.round(track.rate);
                break;
            }
        }
        return w;
    }

    /** OAMD frames as moments: the bed of the frame with the most channels names them, gains as levels. */
    static void objects(Window w, List<TrueHd.Found> found) {
        found.sort((a, b) -> Double.compare(a.t, b.t));
        int[] bed = new int[0];
        for (TrueHd.Found f : found) if (f.frame.bedLabels.length > bed.length) bed = f.frame.bedLabels;
        w.channels = new String[bed.length];
        w.places = new float[bed.length][];
        for (int i = 0; i < bed.length; i++) {
            w.channels[i] = Oamd.LABELS[bed[i]];
            w.places[i] = Room.bedPlace(bed[i]);
        }
        for (TrueHd.Found f : found) {
            float[] lv = new float[bed.length];
            java.util.Arrays.fill(lv, Levels.SILENT);
            if (java.util.Arrays.equals(f.frame.bedLabels, bed)) {
                for (int i = 0; i < bed.length; i++) lv[i] = f.frame.bedOn[i] ? f.frame.bedGain[i] : Levels.SILENT;
            }
            w.moments.add(new Window.Moment(f.t, f.frame.objects, lv));
            w.maxObjects = Math.max(w.maxObjects, f.frame.objects.length);
        }
    }
}
