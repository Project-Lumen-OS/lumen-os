// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import java.util.Arrays;

/**
 * The screen that HDR10, HDR10+ and HDR Vivid are drawn for (stock picture_hdr_enhancement): its size in inches and its gain. One struct takes both,
 * SetScreenMetaData, so the one that stays goes out as the vendor has it. Only the sizes of IMAX Enhanced differ between the firmwares. Plain Java.
 */
public final class HdrScreen {
    /** The vendor calls of the page. */
    public interface Port {
        /** GetScreenMetaData: {gain, size}, null when the vendor did not fill it. */
        int[] screen() throws Exception;

        /** SetScreenMetaData(0, 0, gain, size, 0, 0, 54 zero bytes), as the stock always sends it. */
        int screenSet(int gain, int size) throws Exception;
    }

    /** That of the HIDL stock settings (gmpf), with the three sizes that they offer in IMAX Enhanced. */
    public static final HdrScreen GMPF = new HdrScreen(80, 135, 200);

    /** What {@link #size} and {@link #gain} answer when nothing was sent, because the other value could not be read. */
    public static final int UNREAD = -1;
    /** The picture mode of IMAX Enhanced: it has sizes of its own and one gain, {@link DolbyScreen#GAIN_DEFAULT}. */
    public static final int MODE_IMAX = 2;
    private static final int GAIN = 0, SIZE = 1, HDR_SDR = 0, HDR_HLG = 4;
    private static final int[] SIZES = {80, 90, 100, 110, 120, 130, 140, 150, 160, 170, 180, 190, 200, 250, 300};

    private final int[] imax;

    /** {@code imax}: the sizes that the stock offers in IMAX Enhanced (getHdrCurtainSizeMap). */
    public HdrScreen(int... imax) { this.imax = imax.clone(); }

    /** Stock PictureFactory: while HDR plays, not in Dolby Vision, and in HLG only where bit 8 of capacity_hdr_screen is set. */
    public static boolean shown(int hdrType, boolean hlg) {
        return hdrType > HDR_SDR && hdrType != DolbyScreen.HDR_DOLBY && (hlg || hdrType != HDR_HLG);
    }

    public static boolean gainAllowed(int pictureMode) { return pictureMode != MODE_IMAX; }

    /** The sizes offered in a picture mode. */
    public int[] sizes(int pictureMode) { return (pictureMode == MODE_IMAX ? imax : SIZES).clone(); }

    /** Whether the stock has the size in any mode. */
    public boolean isSize(int v) { return in(SIZES, v) || in(imax, v); }

    /** Another size with the gain of now. The answer is what the vendor has after it. */
    public int size(Port p, int size) throws Exception {
        if (!isSize(size)) throw new IllegalArgumentException("screen size " + size);
        int[] now = p.screen();
        if (now == null || !DolbyScreen.isGain(now[GAIN])) return UNREAD;
        p.screenSet(now[GAIN], size);
        return after(p, SIZE);
    }

    /** Another gain with the size of now. The answer is what the vendor has after it. */
    public int gain(Port p, int gain) throws Exception {
        if (!DolbyScreen.isGain(gain)) throw new IllegalArgumentException("screen gain " + gain);
        int[] now = p.screen();
        if (now == null || !isSize(now[SIZE])) return UNREAD;
        p.screenSet(gain, now[SIZE]);
        return after(p, GAIN);
    }

    /** The values of now once more, false when nothing was sent. A picture reset takes them out of the picture while the getter goes on telling them. */
    public boolean again(Port p) throws Exception {
        int[] now = p.screen();
        if (now == null || !DolbyScreen.isGain(now[GAIN]) || !isSize(now[SIZE])) return false;
        p.screenSet(now[GAIN], now[SIZE]);
        return true;
    }

    private static int after(Port p, int which) throws Exception {
        int[] back = p.screen();
        return back == null ? UNREAD : back[which];
    }

    private static boolean in(int[] list, int v) { return Arrays.stream(list).anyMatch(s -> s == v); }
}
