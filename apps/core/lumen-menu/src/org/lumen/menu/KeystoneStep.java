// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

/**
 * The step of one arrow press on the four-corner keystone screens of every family (the MT9681 CornerActivity of the X50,
 * TITAN, RS30, MIRA and AURA; the core ManualKeystonePanel of the Z9X, RS 20 and Z9X HB; its Play 6 copy), in
 * the units of the vendor call each screen sends: the KstPoint corner coordinates, whole output pixels (3840 x 2160 on
 * the 4K models, 1920 x 1080 on the Play 6).
 * <ul>
 *   <li>Standard (the screen opens so) = the stock step: newsettings KeyStoneManager TRAPEZOIDADJUST_X_2 / _Y_2 =
 *       GmFeatureSupportUtils.getFeatureValue("user_manu_keystone_step_x" / "_y") of the unit's feature.xml as a float,
 *       default 6.0 / 3.375 (no stock feature list sets it except the MIRA 4K: 6.0 / 3.0), added to the coordinate
 *       and rounded by the screen.</li>
 *   <li>Pixel = {@link #PIXEL} on both axes: the smallest move the call can carry. Its coordinates are whole numbers
 *       (AIDL PointCoordinate S16X / S16Y, HIDL KstPoint int) and the vendor writes them as whole output pixels: the
 *       MT9681 FPGA warp registers 0xCD0..0xCDF hold each corner as a 16-bit integer (the vendor library's
 *       DeviceFpga160T::SetWarpMap, live X50 log t13: x 48 -> 54 -> 60 per stock press), the DLPC8445 warp map
 *       takes int16 corners over I2C (Dlp8445ChipBase::SetWarpMapQueued). Nothing finer exists in any family's
 *       call; the warp still resamples the picture, so the inside of the picture moves by fractions of a pixel.</li>
 * </ul>
 * The screen's free held key (MT9681: hold OK, the held gear being the stock reset; core panels: the held gear, hold OK
 * being their reset) switches pixel steps on and off; a new screen starts in standard steps. Plain Java, no Android.
 */
public final class KeystoneStep {
    /** The stock feature keys of the step per press (newsettings KeyStoneManager). */
    public static final String KEY_X = "user_manu_keystone_step_x", KEY_Y = "user_manu_keystone_step_y";
    /** The stock defaults when the unit's feature.xml has no such key. */
    public static final float STOCK_X = 6.0f, STOCK_Y = 3.375f;
    /** The pixel step: one unit of the corner coordinates on both axes. */
    public static final float PIXEL = 1.0f;

    private final float stockX, stockY;
    private boolean pixel;

    /** A step whose standard is {@code stockX} / {@code stockY} (both above 0), in standard steps. */
    public KeystoneStep(float stockX, float stockY) {
        if (!(stockX > 0f) || !(stockY > 0f) || Float.isInfinite(stockX) || Float.isInfinite(stockY)) {
            throw new IllegalArgumentException("keystone step " + stockX + " / " + stockY);
        }
        this.stockX = stockX;
        this.stockY = stockY;
    }

    /** The stock defaults 6.0 / 3.375: the families whose feature lists set no step (Z9X, RS 20, Z9X HB, Play 6). */
    public static KeystoneStep stock() { return new KeystoneStep(STOCK_X, STOCK_Y); }

    /**
     * The standard step of the unit's own feature.xml ({@code null} when it cannot be read: the stock defaults), read as
     * stock: the first line that is not a comment and names the key, its value as a float; no key or a value that is
     * no number = the default (stock simpleCatch). A value of 0 or less would freeze the corner: the default too.
     */
    public static KeystoneStep of(String featureXml) {
        return new KeystoneStep(value(featureXml, KEY_X, STOCK_X), value(featureXml, KEY_Y, STOCK_Y));
    }

    private static float value(String xml, String key, float def) {
        if (xml == null) return def;
        String k = "key=\"" + key + "\"";
        for (String line : xml.split("\n")) {
            int i = line.indexOf(k);
            if (i < 0 || line.trim().startsWith("<!--")) continue;
            int v = line.indexOf("value=\"", i);
            if (v < 0) continue;
            int e = line.indexOf('"', v + 7);
            if (e < 0) continue;
            try {
                float f = Float.parseFloat(line.substring(v + 7, e).trim());
                return f > 0f && !Float.isInfinite(f) ? f : def;
            } catch (NumberFormatException ex) {
                return def;
            }
        }
        return def;
    }

    /** The step of the next press on x, in corner units. */
    public float x() { return pixel ? PIXEL : stockX; }

    /** The step of the next press on y, in corner units. */
    public float y() { return pixel ? PIXEL : stockY; }

    /** The standard (stock) step on x, kept while pixel steps are on. */
    public float stockX() { return stockX; }

    /** The standard (stock) step on y. */
    public float stockY() { return stockY; }

    /** Pixel steps are on. */
    public boolean pixel() { return pixel; }

    /** Pixel steps on / off; returns the new state. */
    public boolean toggle() {
        pixel = !pixel;
        return pixel;
    }

    @Override public String toString() {
        return pixel ? "pixel " + PIXEL : "standard " + stockX + " / " + stockY;
    }
}
