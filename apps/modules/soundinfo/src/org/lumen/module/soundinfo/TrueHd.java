// SPDX-License-Identifier: MIT AND Apache-2.0
// Copyright (c) 2026 Basswaves
// Copyright 2025-2026 Rainbaby
// Derived from two works, each licence kept (see assets/licenses/NOTICE): the access unit walk (header, substream
// directory, extra data, Evolution frame) from the truehd crate 0.7.3, src/structs/access_unit.rs, extra_data.rs and
// sync.rs (truehdd, Copyright 2025-2026 Rainbaby, https://github.com/truehdd/truehdd, Apache License 2.0), and the
// Atmos flag and the timing of the access units (timeOf) from Skrin's src-tauri/src/object_audio.rs and
// sound_objects.rs (https://github.com/basswaves/skrin, Copyright (c) 2026 Basswaves, MIT License). Changes: Java, a streaming walk that
// decodes no sound: every substream segment is stepped over by its end pointer, only the header words and the extra
// data are read.
package org.lumen.module.soundinfo;

import java.util.ArrayList;
import java.util.List;

/**
 * Dolby TrueHD, read without decoding: the major sync's facts (rate, channels, Atmos, peak bit rate) and the OAMD
 * payloads that ride in each access unit's Evolution frame, with their time.
 */
final class TrueHd {
    static final int MAJOR_SYNC = 0xF8726FBA;
    private static final int SIGNATURE = 0xB752;
    /** Major sync flags bit: the extra data of the access units is an Evolution frame. */
    private static final int FLAG_EVOLUTION = 0x1000;
    /** Major sync info length without its extension (from the format sync to the CRC, inclusive). */
    private static final int MAJOR_SYNC_BYTES = 28;
    /** Channels per bit of the 8-channel (and 6-channel) presentation's channel assignment. */
    private static final int[] CHANNELS_PER_BIT = {2, 1, 1, 2, 2, 2, 2, 1, 1, 2, 2, 1, 1};
    /** Height pairs and centre among those bits: front height, top centre, front centre height. */
    private static final int HEIGHT_BITS = 1 << 4 | 1 << 8 | 1 << 11;
    private static final int LFE_BITS = 1 << 2 | 1 << 12;

    /** What the major sync says. */
    static final class Info {
        int rate;
        int channels;
        int lfe;
        int heights;
        boolean atmos;
        long peakBitrate;
        int substreams;
        int flags;

        /** "7.1", "5.1.2", "2.0". */
        String layout() {
            return (channels - lfe - heights) + "." + lfe + (heights > 0 ? "." + heights : "");
        }
    }

    /** One OAMD payload found, at a time in the file's clock. */
    static final class Found {
        final double t;
        final Oamd.Frame frame;
        /** The access unit (or frame) it came in, counted from the reader's start, and its offset in 48 kHz samples. */
        int unit = -1, offset;

        Found(double t, Oamd.Frame frame) {
            this.t = t;
            this.frame = frame;
        }
    }

    /** Reads a major sync starting at {@code b[at]} (its format sync), or null. */
    static Info majorSync(byte[] b, int at) {
        try {
            Bits r = new Bits(b, at, Math.min(MAJOR_SYNC_BYTES, b.length - at));
            if (r.readLong(32) != (MAJOR_SYNC & 0xFFFFFFFFL)) return null;
            Info i = new Info();
            int rateCode = r.read(4);
            r.read(2);                                            // 6ch / 8ch multichannel type
            r.read(2);
            r.read(2);                                            // 2ch modifier
            r.read(2);                                            // 6ch modifier
            int six = r.read(5);
            r.read(2);                                            // 8ch modifier
            int eight = r.read(13);
            if (r.read(16) != SIGNATURE) return null;
            i.flags = r.read(16);
            r.read(16);
            r.read(1);                                            // variable rate
            int peak = r.read(15);
            i.substreams = r.read(4);
            r.read(4);
            int substreamInfo = r.read(8);
            i.rate = rate(rateCode);
            if (i.rate == 0 || i.substreams == 0) return null;
            i.atmos = (substreamInfo >> 7 & 1) != 0;
            int assign = eight != 0 ? eight : six;
            for (int bit = 0; bit < CHANNELS_PER_BIT.length; bit++) {
                if ((assign >> bit & 1) == 0) continue;
                i.channels += CHANNELS_PER_BIT[bit];
                if ((LFE_BITS >> bit & 1) != 0) i.lfe++;
                if ((HEIGHT_BITS >> bit & 1) != 0) i.heights += CHANNELS_PER_BIT[bit];
            }
            if (i.channels == 0) i.channels = 2;
            i.peakBitrate = ((long) peak * i.rate + 8) >> 4;
            return i;
        } catch (Bits.Short e) {
            return null;
        }
    }

    static int rate(int code) {
        switch (code) {
            case 0: return 48_000;
            case 1: return 96_000;
            case 2: return 192_000;
            case 8: return 44_100;
            case 9: return 88_200;
            case 10: return 176_400;
            default: return 0;
        }
    }

    /** The length in bytes of the major sync at {@code b[at]} (its extension included). */
    static int majorSyncLength(byte[] b, int at) {
        if (at + 27 > b.length) return -1;
        int n = MAJOR_SYNC_BYTES;
        if ((b[at + 25] & 1) != 0) n += 2 + (b[at + 26] >> 4 & 0xF) * 2;
        return n;
    }

    static boolean isMajorSync(byte[] b, int at) {
        return at + 10 <= b.length && (b[at] & 0xff) == 0xF8 && (b[at + 1] & 0xff) == 0x72 && (b[at + 2] & 0xff) == 0x6F
                && (b[at + 3] & 0xff) == 0xBA && (b[at + 8] & 0xff) == 0xB7 && (b[at + 9] & 0xff) == 0x52;
    }

    /**
     * A streaming walk over a track's bytes, handed over block by block with each block's time. Access units are
     * found from the first major sync, each by its length; a unit whose header parity fails is dropped and the walk
     * waits for the next major sync. Never throws on any input.
     */
    static final class Reader {
        private static final int MAX_KEEP = 1 << 20;
        private byte[] buf = new byte[0];
        private int len;
        /** Stream offset of buf[0], and of each pushed block with its time. */
        private long base;
        private final List<long[]> starts = new ArrayList<>();
        private final List<Double> times = new ArrayList<>();
        private boolean synced;
        private int units;
        private Info info;
        private int lastBlock = -1, inBlock;
        final List<Found> found = new ArrayList<>();

        Info info() { return info; }

        void push(double t, byte[] data, int from, int n) {
            if (n <= 0) return;
            starts.add(new long[] {base + len});
            times.add(t);
            if (len + n > buf.length) buf = java.util.Arrays.copyOf(buf, Math.max(len + n, buf.length * 2));
            System.arraycopy(data, from, buf, len, n);
            len += n;
            walk();
        }

        private void walk() {
            int at = 0;
            while (true) {
                if (!synced) {
                    int s = findSync(at);
                    if (s < 0) {
                        at = Math.max(at, len - 14);
                        break;
                    }
                    at = s;
                    synced = true;
                }
                if (at + 4 > len) break;
                int words = (buf[at] & 0x0F) << 8 | buf[at + 1] & 0xff;
                int size = words * 2;
                if (size < 4) {
                    synced = false;
                    at++;
                    continue;
                }
                if (at + size > len) {
                    if (size > MAX_KEEP) {
                        synced = false;
                        at++;
                        continue;
                    }
                    break;
                }
                if (!unit(at, size)) synced = false;
                at += synced ? size : 1;
            }
            // keep what is not yet walked
            if (at > 0) {
                System.arraycopy(buf, at, buf, 0, len - at);
                len -= at;
                base += at;
            }
            if (len > MAX_KEEP) {
                base += len;
                len = 0;
                synced = false;
            }
        }

        /** A unit begins where a major sync follows the 4 header bytes. */
        private int findSync(int from) {
            for (int i = Math.max(0, from); i + 14 <= len; i++) if (isMajorSync(buf, i + 4)) return i;
            return -1;
        }

        /** One access unit at buf[at .. at + size); false when its header does not check out. */
        private boolean unit(int at, int size) {
            double t = timeOf(base + at);
            int index = units++;
            int p = at + 4;
            if (isMajorSync(buf, p)) {
                Info i = majorSync(buf, p);
                int n = majorSyncLength(buf, p);
                if (i == null || n < 0) return false;
                info = i;
                p += n;
            }
            if (info == null) return false;
            int parity = xor(buf, at, 4);
            int dir = p;
            int lastEnd = 0;
            for (int s = 0; s < info.substreams; s++) {
                if (p + 2 > at + size) return false;
                int w = (buf[p] & 0xff) << 8 | buf[p + 1] & 0xff;
                p += 2;
                if ((w & 0x8000) != 0) p += 2;                    // the extra substream word (DRC)
                lastEnd = w & 0x0FFF;
            }
            if (p > at + size) return false;
            parity ^= xor(buf, dir, p - dir);
            if (((parity >> 4 ^ parity) & 0xF) != 0xF) return false;
            int extra = p + lastEnd * 2;
            if ((info.flags & FLAG_EVOLUTION) != 0 && extra + 2 <= at + size) evolution(t, index, extra, at + size);
            return true;
        }

        private void evolution(double t, int index, int from, int end) {
            int header = (buf[from] & 0xff) << 8 | buf[from + 1] & 0xff;
            int words = header & 0x0FFF;
            if (header == 0 || from + 2 + words * 2 > end || words < 1) return;
            int frameBytes = (buf[from + 2] & 0x0F) << 8 | buf[from + 3] & 0xff;
            if (frameBytes == 0 || frameBytes * 8 + 24 > words * 16) return;
            int start = from + 4;
            Bits r = new Bits(buf, start, frameBytes);
            List<Emdf.Payload> payloads = Emdf.container(r, (long) (start + frameBytes) * 8);
            if (payloads == null) return;
            for (Emdf.Payload pl : payloads) {
                if (pl.id != Emdf.OAMD) continue;
                Oamd.Frame f = Oamd.read(pl.bytes);
                if (f == null) continue;
                double offset = Math.max(0, pl.sampleOffset) + f.sampleOffset;
                Found fd = new Found(t + offset / 48_000.0, f);
                fd.unit = index;
                fd.offset = (int) offset;
                found.add(fd);
            }
        }

        /** The time of the access unit at stream offset {@code off}: its block's time plus whole units before it. */
        private double timeOf(long off) {
            int i = starts.size() - 1;
            while (i > 0 && starts.get(i)[0] > off) i--;
            if (i < 0) return 0;
            if (i != lastBlock) {
                lastBlock = i;
                inBlock = 0;
            }
            double unit = info != null && info.rate % 44_100 == 0 ? 40.0 / 44_100 : 1.0 / 1200;
            return times.get(i) + inBlock++ * unit;
        }

        private static int xor(byte[] b, int from, int n) {
            int x = 0;
            for (int i = 0; i < n; i++) x ^= b[from + i] & 0xff;
            return x;
        }
    }

    private TrueHd() {}
}
