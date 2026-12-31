// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

/**
 * Values of the picture settings as the vendor keeps them for the input, the picture mode and the signal on screen, each over the calls
 * of its own row. One adapter per interface to the hardware ({@link GameHal#picture}). A call that a projector does not have throws, and
 * nothing is sent then. On the HAL thread; every value but the dynamic black is 0 .. {@value #MAX}.
 */
public interface PictureValues {
    int MAX = 100;
    /** Brightness, contrast, saturation, sharpness; from {@link #WHITE} on the 2-point white balance: the gains of red, green and blue, the offsets. */
    int SINGLES = 10, WHITE = 4;
    /** The colour correction: hue, saturation, lightness. */
    int KINDS = 3;

    int single(int item) throws Exception;

    void setSingle(int item, int value) throws Exception;

    /** The grey levels of the 11-point white balance, in percent. */
    int[] levels();

    /** Red, green and blue at a grey level, null when they are not told. */
    int[] point(int level) throws Exception;

    void setPoint(int level, int red, int green, int blue) throws Exception;

    /** One kind of the colour correction for all colours, null when it is not told. */
    int[] colors(int kind) throws Exception;

    void setColors(int kind, int[] all) throws Exception;

    /** The dynamic black and what belongs to its switch, for {@link #setBlack} alone; null: this projector has none. */
    int[] black() throws Exception;

    /** {@link #black} as it was before: only what is another one now is sent. */
    void setBlack(int[] was) throws Exception;

    /**
     * The user has reset the dynamic black, in the picture on screen or {@code everywhere}, and the vendor has done it: what Lumen owes him of it there (a
     * switch that an option or an add-on has off, org.lumen.aipq.ThreeDBlack) is from before the reset, and does not come back.
     */
    void blackReset(boolean everywhere) throws Exception;

    /** The size and the gain of the screen that an HDR picture is made for go out again; nothing on a projector without them. */
    default void screenAgain() throws Exception {}

    static boolean valid(int v) { return v >= 0 && v <= MAX; }

    static boolean valid(int[] all) {
        if (all == null) return false;
        for (int v : all) if (!valid(v)) return false;
        return true;
    }
}
