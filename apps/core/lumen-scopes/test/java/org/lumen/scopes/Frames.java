// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.scopes;

import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;

import org.lumen.core.FrameFeed;
import org.lumen.moduleapi.CoreProtocol;

/**
 * Synthetic frames as Lumen Core's analysis feed answers them: a picture of captured 8-bit R', G', B' (full range, as
 * the display path hands them to the capture) goes through Core's own reduction ({@code FrameFeed.reduce} of
 * lumen-core, the one the frames.feed verb serves: the Y' histogram, max, APL, P99.5, the 160 x 90 Y' plane and the
 * 80 x 45 Cb, Cr planes), and the answer map carries what the design notes list. {@code peak} (the brightest
 * channel of the brightest 0.05 %, frames.stats' DBLE peak) is computed here as FrameStats does. Sources in Y'CbCr
 * (limited or full range, BT.709 or BT.2020) become captured R', G', B' by the display path's expansion to full range
 * ({@link #fromYcc}).
 */
final class Frames {
    static final int W = CoreProtocol.FEED_W, H = CoreProtocol.FEED_H;

    private Frames() {}

    /** Packed 0xRRGGBB of codes. */
    static int rgb(int r, int g, int b) {
        return (clamp(r) << 16) | (clamp(g) << 8) | clamp(b);
    }

    /** Packed codes of R', G', B' in 0..1. */
    static int rgb(double r, double g, double b) {
        return rgb((int) Math.round(r * 255), (int) Math.round(g * 255), (int) Math.round(b * 255));
    }

    static int clamp(int v) { return Math.max(0, Math.min(255, v)); }

    /**
     * The captured R', G', B' of a Y'CbCr source pixel: decoded with its own encoding {@code m} and range (limited:
     * Y' 16..235, C 16..240 around 128; full: Y' 0..255, C around 128 by 255) and expanded to full range.
     */
    static int fromYcc(int y, int cb, int cr, boolean limited, Matrix m) {
        double yy = limited ? (y - 16) / 219.0 : y / 255.0;
        double cc = limited ? 224.0 : 255.0;
        double[] e = m.decode(yy, (cb - 128) / cc, (cr - 128) / cc);
        return rgb(e[0], e[1], e[2]);
    }

    static int r(int px) { return (px >>> 16) & 0xff; }

    static int g(int px) { return (px >>> 8) & 0xff; }

    static int b(int px) { return px & 0xff; }

    /** One flat colour. */
    static int[] flat(int px) {
        int[] f = new int[W * H];
        java.util.Arrays.fill(f, px);
        return f;
    }

    /** The feed answer of a picture (W x H packed R', G', B'), every plane and stat, transfer {@code transfer}. */
    static Map<String, Object> feed(int[] px, String transfer, long seq) {
        ByteBuffer buf = ByteBuffer.allocate(px.length * 4);
        int[] brightest = new int[256];
        for (int i = 0; i < px.length; i++) {
            buf.put(i * 4, (byte) r(px[i]));
            buf.put(i * 4 + 1, (byte) g(px[i]));
            buf.put(i * 4 + 2, (byte) b(px[i]));
            buf.put(i * 4 + 3, (byte) 0xff);
            brightest[Math.max(r(px[i]), Math.max(g(px[i]), b(px[i])))]++;
        }
        FrameFeed f = FrameFeed.reduce(seq, buf, W, H, W * 4, true);
        int peak = 0;
        long acc = 0;
        for (int c = 255; c > 0; c--) {
            acc += brightest[c];
            if (acc * 10000L >= 5L * px.length) {
                peak = c;
                break;
            }
        }
        Map<String, Object> m = new HashMap<>();
        m.put(CoreProtocol.KEY_OK, true);
        m.put(CoreProtocol.KEY_SEQ, f.seq);
        m.put(CoreProtocol.KEY_TRANSFER, transfer);
        m.put(CoreProtocol.KEY_HIST, f.hist);
        m.put(CoreProtocol.KEY_MAX, f.max);
        m.put(CoreProtocol.KEY_PEAK, peak);
        m.put(CoreProtocol.KEY_APL, f.apl);
        m.put(CoreProtocol.KEY_P995, f.p995);
        m.put(CoreProtocol.KEY_PIXELS, f.pixels);
        m.put(CoreProtocol.KEY_DBLE_LEVEL, "high");
        m.put(CoreProtocol.KEY_FW, FrameFeed.W);
        m.put(CoreProtocol.KEY_FH, FrameFeed.H);
        m.put(CoreProtocol.KEY_LUMA, f.luma);
        m.put(CoreProtocol.KEY_CB, f.cb);
        m.put(CoreProtocol.KEY_CR, f.cr);
        return m;
    }

    static Feed of(int[] px, String transfer) { return Feed.of(feed(px, transfer, 1)); }

    /** Y' of a captured pixel as Core reduces it (FrameStats.luma: BT.709 weights in 1/256, rounded down). */
    static int luma(int px) {
        return (54 * r(px) + 183 * g(px) + 19 * b(px)) >> 8;
    }
}
