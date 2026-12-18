// SPDX-License-Identifier: MIT
// Copyright (c) 2026 Basswaves
// Derived from Skrin (https://github.com/basswaves/skrin, Copyright (c) 2026 Basswaves, MIT License; see
// assets/licenses/NOTICE): the walk through an independent E-AC-3 frame's bit stream information up to
// flag_ec3_extension_type_a, from src-tauri/src/object_audio.rs (which follows ETSI TS 102 366 Annex E), and the rule
// that an independent frame of substream 0 starts a new stretch of time, from src-tauri/src/sound_objects.rs.
// Changes: Java; the summing of a stretch's frames (rate, channels, bit rate, objects) and the AC-3 header are
// added for the Sound info module.
package org.lumen.module.soundinfo;

import java.util.ArrayList;
import java.util.List;

/**
 * Dolby Digital (AC-3) and Dolby Digital Plus (E-AC-3), read from their sync frame headers without decoding: rate,
 * channels, bit rate, whether objects ride along (Joint Object Coding, flag_ec3_extension_type_a) and the OAMD
 * payloads of the EMDF containers in each frame, with their time.
 */
final class Eac3 {
    private static final int[] AC3_WORDS_48K = {64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 384, 448, 512, 640, 768,
            896, 1024, 1152, 1280};
    private static final int[] AC3_KBPS = {32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 384, 448, 512,
            576, 640};
    /** Channels of each acmod (1+1, 1/0, 2/0, 3/0, 2/1, 3/1, 2/2, 3/2), without the LFE. */
    private static final int[] ACMOD_CHANNELS = {2, 1, 2, 3, 3, 4, 4, 5};

    /** One sync frame's header. */
    static final class Frame {
        boolean eac3;
        /** E-AC-3 stream type: 0 independent, 1 dependent, 2 AC-3 converted; 0 for AC-3. */
        int strmtyp;
        int substream;
        int size;
        int rate;
        int blocks;
        int acmod;
        boolean lfe;
        /** Dependent frame: extra channels it adds (its channel map beyond the 5.1 it replaces), and heights among them. */
        int extraChannels, extraHeights;
        /** Independent E-AC-3: objects ride along (JOC). */
        boolean joc;
        long bitrate;

        int samples() { return blocks * 256; }

        /** Starts a new stretch of time: an independent frame of substream 0 (dependent ones run alongside). */
        boolean timeStarts() { return strmtyp != 1 && substream == 0; }
    }

    /** What a track is, summed over the frames of one stretch. */
    static final class Info {
        boolean eac3, joc;
        int rate, channels, lfe, heights;
        long bitrate;

        String layout() { return (channels - lfe - heights) + "." + lfe + (heights > 0 ? "." + heights : ""); }
    }

    private Eac3() {}

    /** The sync frame header at {@code b[at]}, or null (no sync word, unreadable, or not wholly in the bytes). */
    static Frame header(byte[] b, int at, int end) {
        try {
            if (at < 0 || at + 6 > end || (b[at] & 0xff) != 0x0B || (b[at + 1] & 0xff) != 0x77) return null;
            int bsid = (b[at + 5] & 0xff) >> 3;
            return bsid <= 10 ? ac3(b, at, end) : bsid <= 16 ? eac3(b, at, end) : null;
        } catch (Bits.Short e) {
            return null;
        }
    }

    private static Frame ac3(byte[] b, int at, int end) {
        Bits r = new Bits(b, at, end - at);
        r.skip(32);                                               // sync word, crc1
        int fscod = r.read(2);
        int code = r.read(6);
        if (fscod == 3 || code / 2 >= AC3_WORDS_48K.length) return null;
        int words = AC3_WORDS_48K[code / 2];
        int size = 2 * (fscod == 0 ? words : fscod == 1 ? words * 160 / 147 + (code & 1) : words * 3 / 2);
        r.read(5);                                                // bsid
        r.read(3);                                                // bsmod
        Frame f = new Frame();
        f.acmod = r.read(3);
        if ((f.acmod & 1) != 0 && f.acmod != 1) r.read(2);        // cmixlev
        if ((f.acmod & 4) != 0) r.read(2);                        // surmixlev
        if (f.acmod == 2) r.read(2);                              // dsurmod
        f.lfe = r.flag();
        f.size = size;
        f.rate = new int[] {48_000, 44_100, 32_000}[fscod];
        f.blocks = 6;
        f.bitrate = AC3_KBPS[code / 2] * 1000L;
        return at + size <= end ? f : null;
    }

    private static Frame eac3(byte[] b, int at, int end) {
        Bits r = new Bits(b, at, end - at);
        r.skip(16);
        Frame f = new Frame();
        f.eac3 = true;
        f.strmtyp = r.read(2);
        f.substream = r.read(3);
        f.size = (r.read(11) + 1) * 2;
        if (at + f.size > end || f.strmtyp == 3) return null;
        int fscod = r.read(2);
        if (fscod == 3) {
            int fscod2 = r.read(2);
            if (fscod2 == 3) return null;
            f.rate = new int[] {24_000, 22_050, 16_000}[fscod2];
            f.blocks = 6;
        } else {
            f.rate = new int[] {48_000, 44_100, 32_000}[fscod];
            f.blocks = new int[] {1, 2, 3, 6}[r.read(2)];
        }
        f.acmod = r.read(3);
        f.lfe = r.flag();
        r.read(5);                                                // bsid
        f.bitrate = (long) f.size * 8 * f.rate / f.samples();
        int programmes = f.acmod == 0 ? 2 : 1;
        for (int p = 0; p < programmes; p++) {
            r.read(5);                                            // dialnorm
            if (r.flag()) r.read(8);                              // compr
        }
        if (f.strmtyp == 1) {
            if (r.flag()) chanmap(f, r.read(16));
            return f;
        }
        f.joc = extensionA(r, f, programmes, fscod);
        return f;
    }

    /** A dependent frame's channel map: channels beyond the five main ones and the LFE, heights among them. */
    private static void chanmap(Frame f, int map) {
        // bit 0 is the most significant: L, C, R, Ls, Rs, Lc/Rc, Lrs/Rrs, Cs, Ts, Lsd/Rsd, Lw/Rw, Vhl/Vhr, Vhc, Lts/Rts,
        // LFE2, LFE
        int[] per = {1, 1, 1, 1, 1, 2, 2, 1, 1, 2, 2, 2, 1, 2, 1, 1};
        for (int bit = 5; bit <= 13; bit++) {
            if ((map >> (15 - bit) & 1) == 0) continue;
            f.extraChannels += per[bit];
            if (bit == 11 || bit == 12 || bit == 13 || bit == 8) f.extraHeights += per[bit];
        }
    }

    /** flag_ec3_extension_type_a of an independent frame (its first addbsi byte's lowest bit). */
    private static boolean extensionA(Bits r, Frame f, int programmes, int fscod) {
        int acmod = f.acmod;
        int numblks = f.blocks;
        if (r.flag()) {                                           // mixing metadata
            if (acmod > 2) r.read(2);
            if ((acmod & 1) != 0 && acmod > 2) r.read(6);
            if ((acmod & 4) != 0) r.read(6);
            if (f.lfe && r.flag()) r.read(5);
            for (int p = 0; p < programmes; p++) if (r.flag()) r.read(6);
            if (r.flag()) r.read(6);
            switch (r.read(2)) {
                case 1: r.read(5); break;
                case 2: r.read(12); break;
                case 3: r.skip((r.read(5) + 2) * 8L); break;
                default: break;
            }
            if (acmod < 2) {
                if (r.flag()) r.read(14);
                if (acmod == 0 && r.flag()) r.read(14);
            }
            if (r.flag()) {
                if (numblks == 1) r.read(5);
                else for (int i = 0; i < numblks; i++) if (r.flag()) r.read(5);
            }
        }
        if (r.flag()) {                                           // informational metadata
            r.read(3);
            r.read(2);
            if (acmod == 2) r.read(4);
            else if (acmod >= 6) r.read(2);
            for (int p = 0; p < programmes; p++) if (r.flag()) r.read(8);
            if (fscod < 3) r.read(1);
        }
        if (numblks != 6) r.read(1);                              // convsync
        if (!r.flag()) return false;                              // addbsie
        r.read(6);                                                // addbsil
        return (r.read(8) & 1) != 0;
    }

    /** Streaming reader: frames, their time, the track's facts and the OAMD payloads (JOC objects). */
    static final class Reader {
        final Info info = new Info();
        final List<TrueHd.Found> found = new ArrayList<>();
        private boolean seen;

        void push(double t, byte[] data, int from, int n) {
            int end = from + n;
            int at = from;
            long samples = 0;
            int rate = 48_000;
            while (at < end) {
                Frame f = header(data, at, end);
                if (f == null) {
                    at++;
                    continue;
                }
                rate = f.rate;
                double when = t + samples / (double) rate;
                note(f);
                if (f.eac3) for (Emdf.Payload p : Emdf.scan(data, at, f.size)) {
                    Oamd.Frame o = Oamd.read(p.bytes);
                    if (o == null) continue;
                    double offset = Math.max(0, p.sampleOffset) + o.sampleOffset;
                    found.add(new TrueHd.Found(when + offset / 48_000.0, o));
                }
                if (f.timeStarts()) samples += f.samples();
                at += f.size;
            }
        }

        private void note(Frame f) {
            if (f.strmtyp == 1) {
                info.eac3 = true;
                if (seen) {
                    info.channels = Math.max(info.channels, baseChannels() + f.extraChannels);
                    info.heights = Math.max(info.heights, f.extraHeights);
                }
                return;
            }
            if (f.substream != 0) return;
            info.eac3 |= f.eac3;
            info.rate = f.rate;
            info.lfe = f.lfe ? 1 : 0;
            if (!seen) info.channels = ACMOD_CHANNELS[f.acmod] + info.lfe;
            info.joc |= f.joc;
            info.bitrate = f.bitrate;
            seen = true;
            lastAcmod = f.acmod;
        }

        private int lastAcmod = 7;

        private int baseChannels() { return ACMOD_CHANNELS[lastAcmod] + info.lfe; }
    }
}
