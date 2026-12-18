// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.scopes;

import java.util.Map;

import org.lumen.moduleapi.CoreProtocol;

/**
 * One answer of Lumen Core's analysis feed (frames.feed, Core API level 9), as a module reads it: the frame's number, the
 * signal's transfer, the stats of the whole captured frame (the 256-bin histogram of Y' codes, the highest Y', the
 * brightest 0.05 % by the brightest channel that the projector's dynamic black goes by, the mean in per mille of 255)
 * and, when asked, the 160 x 90 Y' plane and the 80 x 45 Cb and Cr planes (offset binary, 128 neutral, BT.709 of the
 * captured R', G', B'; {@link #chroma}). Y' is BT.709 on the captured 8-bit R', G', B', full range: the display path
 * has already expanded a limited range source, so a source's black at 16 that was not expanded shows as 16, as a
 * scope should show it. A missing key reads as absent (-1, null), never as zero light. Plain Java.
 */
public final class Feed {
    /** One chroma code step: Cb = (code - 128) / 255 (full range, -0.5..0.5). */
    public static final double CHROMA_SCALE = 255.0, CHROMA_ZERO = 128.0;

    public final long seq;
    /** sdr, pq, hlg, or "" when Core does not know. */
    public final String transfer;
    /** The Y' code histogram (256 bins), null when not given; {@link #pixels} its sum. */
    public final int[] hist;
    public final int pixels, max, peak, apl, p995;
    /** high, low or "" (the user's DBLE strength as Core reads it). */
    public final String dbleLevel;
    /** The Y' plane ({@link #fw} x {@link #fh}) and the Cb, Cr planes (half each way), null when not given. */
    public final byte[] luma, cb, cr;
    public final int fw, fh;
    /** Why there is no frame (secure, no_video), null when there is one. */
    public final String refused;

    Feed(long seq, String transfer, int[] hist, int pixels, int max, int peak, int apl, int p995, String dbleLevel,
            byte[] luma, byte[] cb, byte[] cr, int fw, int fh, String refused) {
        this.seq = seq;
        this.transfer = transfer == null ? "" : transfer;
        this.hist = hist;
        this.pixels = pixels;
        this.max = max;
        this.peak = peak;
        this.apl = apl;
        this.p995 = p995;
        this.dbleLevel = dbleLevel == null ? "" : dbleLevel;
        this.luma = luma;
        this.cb = cb;
        this.cr = cr;
        this.fw = fw;
        this.fh = fh;
        this.refused = refused;
    }

    /** The feed answer of a call, null when the call failed (no Core, an older Core, no frames capability). */
    public static Feed of(Map<String, Object> r) {
        if (r == null || !Boolean.TRUE.equals(r.get(CoreProtocol.KEY_OK))) return null;
        String refused = null;
        Object f = r.get(CoreProtocol.KEY_REFUSED);
        if (f instanceof String && !((String) f).isEmpty()) refused = (String) f;
        else if (Boolean.TRUE.equals(f)) refused = str(r, CoreProtocol.KEY_REASON, CoreProtocol.WHY_NO_VIDEO);
        int[] hist = r.get(CoreProtocol.KEY_HIST) instanceof int[] ? (int[]) r.get(CoreProtocol.KEY_HIST) : null;
        if (hist != null && hist.length != 256) hist = null;
        int pixels = i(r, CoreProtocol.KEY_PIXELS, -1);
        if (hist != null && pixels <= 0) {
            pixels = 0;
            for (int n : hist) pixels += n;
        }
        int fw = i(r, CoreProtocol.KEY_FW, CoreProtocol.FEED_W), fh = i(r, CoreProtocol.KEY_FH, CoreProtocol.FEED_H);
        byte[] luma = bytes(r, CoreProtocol.KEY_LUMA, fw * fh);
        byte[] cb = bytes(r, CoreProtocol.KEY_CB, (fw / 2) * (fh / 2)), cr = bytes(r, CoreProtocol.KEY_CR, (fw / 2) * (fh / 2));
        if (cb == null || cr == null) cb = cr = null;
        Object seq = r.get(CoreProtocol.KEY_SEQ);
        return new Feed(seq instanceof Long ? (Long) seq : seq instanceof Integer ? (Integer) seq : -1L,
                str(r, CoreProtocol.KEY_TRANSFER, ""), hist, pixels, i(r, CoreProtocol.KEY_MAX, -1),
                i(r, CoreProtocol.KEY_PEAK, -1), i(r, CoreProtocol.KEY_APL, -1), i(r, CoreProtocol.KEY_P995, -1),
                str(r, CoreProtocol.KEY_DBLE_LEVEL, ""), luma, cb, cr, fw, fh, refused);
    }

    /** Cb or Cr (-0.5..0.5) of a chroma code. */
    public static double chroma(int code) { return ((code & 0xff) - CHROMA_ZERO) / CHROMA_SCALE; }

    /** A frame came (no refusal) with stats. */
    public boolean stats() { return refused == null && hist != null; }

    private static int i(Map<String, Object> r, String k, int none) {
        Object v = r.get(k);
        return v instanceof Integer ? (Integer) v : v instanceof Long ? (int) (long) (Long) v : none;
    }

    private static String str(Map<String, Object> r, String k, String none) {
        Object v = r.get(k);
        return v instanceof String ? (String) v : none;
    }

    /** A plane of exactly {@code n} bytes, null otherwise (a plane of another size is not read). */
    private static byte[] bytes(Map<String, Object> r, String k, int n) {
        Object v = r.get(k);
        return v instanceof byte[] && ((byte[]) v).length == n && n > 0 ? (byte[]) v : null;
    }
}
