// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.soundinfo;

/**
 * DTS, read from the core frame header and the extension substream's sync words, without decoding: rate, channels,
 * bit rate and the kind (DTS, DTS-HD High Resolution, DTS-HD Master Audio, DTS Express). DTS:X is not told apart: its
 * mark and its objects live inside the lossless extension, which only a DTS decoder reads.
 */
final class Dts {
    static final int CORE_SYNC = 0x7FFE8001;
    static final int EXSS_SYNC = 0x64582025;
    static final int XLL_SYNC = 0x41A29547;
    static final int XBR_SYNC = 0x655E315E;
    static final int LBR_SYNC = 0x0A801921;
    private static final int[] RATES = {0, 8000, 16000, 32000, 0, 0, 11025, 22050, 44100, 0, 0, 12000, 24000, 48000,
            0, 0};
    private static final int[] KBPS = {32, 56, 64, 96, 112, 128, 192, 224, 256, 320, 384, 448, 512, 576, 640, 768, 960,
            1024, 1152, 1280, 1344, 1408, 1411, 1472, 1536, 1920, 2048, 3072, 3840, 0, 0, 0};
    /** Channels of each AMODE (0..15), without the LFE. */
    private static final int[] AMODE_CHANNELS = {1, 2, 2, 2, 2, 3, 3, 4, 4, 5, 6, 6, 6, 7, 8, 8};

    enum Kind { CORE, HD, HRA, MA, EXPRESS }

    /** What the track is. */
    static final class Info {
        Kind kind = Kind.CORE;
        int rate, channels, lfe;
        long bitrate;

        String layout() { return (channels - lfe) + "." + lfe; }
    }

    private Dts() {}

    /** Reads the first core frame (and whatever extension substream follows it) of {@code b[from .. from + n)}. */
    static Info read(byte[] b, int from, int n) {
        int end = Math.min(b.length, from + n);
        for (int at = Math.max(0, from); at + 16 <= end; at++) {
            if (word(b, at) == CORE_SYNC) {
                Info i = core(b, at, end);
                if (i != null) return i;
            } else if (word(b, at) == EXSS_SYNC) {
                // a track of only an extension substream: DTS Express or a lossless stream without core
                Info i = new Info();
                i.kind = has(b, at, end, LBR_SYNC) ? Kind.EXPRESS : has(b, at, end, XLL_SYNC) ? Kind.MA : Kind.HD;
                return i;
            }
        }
        return null;
    }

    private static Info core(byte[] b, int at, int end) {
        try {
            Bits r = new Bits(b, at, end - at);
            r.skip(32);
            r.read(1);                                            // frame type
            r.read(5);                                            // deficit samples
            r.read(1);                                            // crc present
            r.read(7);                                            // blocks
            int size = r.read(14) + 1;
            int amode = r.read(6);
            int sfreq = r.read(4);
            int rate = r.read(5);
            r.read(1);
            r.read(1);                                            // dynamic range
            r.read(1);                                            // time stamp
            r.read(1);                                            // aux
            r.read(1);                                            // hdcd
            r.read(3);                                            // extension audio id
            r.read(1);                                            // extension audio
            r.read(1);                                            // audio sync
            int lff = r.read(2);
            if (size < 96 || RATES[sfreq] == 0) return null;
            Info i = new Info();
            i.rate = RATES[sfreq];
            i.lfe = lff == 1 || lff == 2 ? 1 : 0;
            i.channels = (amode < AMODE_CHANNELS.length ? AMODE_CHANNELS[amode] : 2) + i.lfe;
            i.bitrate = KBPS[rate] * 1000L;
            int next = at + size;
            if (next + 4 <= end && word(b, next) == EXSS_SYNC) {
                i.kind = has(b, next, end, XLL_SYNC) ? Kind.MA : has(b, next, end, XBR_SYNC) ? Kind.HRA : Kind.HD;
                i.bitrate = 0;                                    // the core's rate is not the track's
            }
            return i;
        } catch (Bits.Short e) {
            return null;
        }
    }

    /** Whether the extension substream starting at {@code at} carries {@code sync} in its first 16 KB. */
    private static boolean has(byte[] b, int at, int end, int sync) {
        int stop = Math.min(end, at + 16 * 1024);
        for (int i = at + 4; i + 4 <= stop; i++) if (word(b, i) == sync) return true;
        return false;
    }

    static int word(byte[] b, int at) {
        return (b[at] & 0xff) << 24 | (b[at + 1] & 0xff) << 16 | (b[at + 2] & 0xff) << 8 | b[at + 3] & 0xff;
    }
}
