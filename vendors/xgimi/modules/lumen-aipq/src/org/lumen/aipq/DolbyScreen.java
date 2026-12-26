// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

/**
 * The screen that Dolby Vision is drawn for (stock picture_dolby_curtain, the same on every model that has it): its size in inches and its gain.
 * One call takes both, setDolbyVisionTmax(gain, size), so the one that stays goes out as the vendor has it. Plain Java.
 */
public final class DolbyScreen {
    /** The vendor calls of the page. */
    public interface Port {
        /** getDolbyVisionTmaxSize(). */
        int dvSize() throws Exception;

        /** getDolbyVisionTmaxGain(). */
        int dvGain() throws Exception;

        /** setDolbyVisionTmax(gain, size). */
        boolean dvSet(int gain, int size) throws Exception;
    }

    /** getHdrType while Dolby Vision plays. */
    public static final int HDR_DOLBY = 2;
    /** The gain times ten, 0.5 to 2.0. The HDR screen has the same ones. */
    public static final int GAIN_MIN = 5, GAIN_MAX = 20;
    /** What the stock sends for a value that it could not read. */
    public static final int GAIN_DEFAULT = 10, SIZE_DEFAULT = 100;
    private static final int[] SIZES = {80, 88, 90, 100, 110, 120, 130, 140, 150, 160, 170, 180, 190, 200, 250, 300};

    private DolbyScreen() {}

    /** The page is one of Dolby Vision, and the vendor takes its values only then. */
    public static boolean shown(int hdrType) { return hdrType == HDR_DOLBY; }

    public static boolean isGain(int v) { return v >= GAIN_MIN && v <= GAIN_MAX; }

    public static boolean isSize(int v) {
        for (int s : SIZES) if (s == v) return true;
        return false;
    }

    /** Another size with the gain of now. The answer is what the vendor has after it. */
    public static int size(Port p, int size) throws Exception {
        if (!isSize(size)) throw new IllegalArgumentException("Dolby Vision size " + size);
        p.dvSet(gainOf(p), size);
        return p.dvSize();
    }

    /** Another gain with the size of now. The answer is what the vendor has after it. */
    public static int gain(Port p, int gain) throws Exception {
        if (!isGain(gain)) throw new IllegalArgumentException("Dolby Vision gain " + gain);
        p.dvSet(gain, sizeOf(p));
        return p.dvGain();
    }

    /** The values of now once more: the vendor draws its tables anew. */
    public static boolean again(Port p) throws Exception { return p.dvSet(gainOf(p), sizeOf(p)); }

    private static int gainOf(Port p) throws Exception {
        int g = p.dvGain();
        return isGain(g) ? g : GAIN_DEFAULT;
    }

    private static int sizeOf(Port p) throws Exception {
        int s = p.dvSize();
        return isSize(s) ? s : SIZE_DEFAULT;
    }
}
