// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

/**
 * The style filter over the picture (stock picture_3d_lut_bt): a table of colours that the settings app of XGIMI loads from its server and
 * hands to the vendor by its path. Lumen has no filters of its own. It only shows one that was set there, and takes it back. Plain Java.
 */
public final class StyleFilter {
    /** The options of the row: the colours of the model, or a filter. */
    public static final String ORIGINAL = "original", FILTER = "custom";
    static final int MODE_IMAX = 2;

    private StyleFilter() {}

    /** The table of the model's own colours, which the stock sets for "original". */
    public static String original(String model) { return "/mnt/vendor/xgimiconfig/" + model + "/HDR/3dlut0.cube"; }

    /** The option for the path that the vendor names. Without one it draws with the colours of the model. */
    public static String token(String path, String model) {
        return path == null || path.isEmpty() || path.equals(original(model)) ? ORIGINAL : FILTER;
    }

    /** IMAX Enhanced takes no filter (stock imax_enhanced_mutex_3d_lut). */
    public static boolean allowed(int pictureMode) { return pictureMode != MODE_IMAX; }
}
