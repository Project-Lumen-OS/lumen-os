// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ak;

/** Which pattern the stock of a unit draws for the auto keystone, by its feature list (SystemUI FeatureUtils, AK2Window.show 107 / 109). */
final class StockPattern {
    /** The key points of the lattice that the camera looks for. */
    static final String LATTICE = "/mnt/vendor/xgimiconfig/public/AK/config.yaml";
    /** The keys of the feature list (SUPPORT_ADAPTIVED_AK, FEATURE_AK4_IMAGE_TYPE). */
    static final String KEY_ADAPTIVE = "support_Adaptived_AK", KEY_IMAGE = "obstacle_ak_image_type";

    private StockPattern() {}

    /**
     * True for the board ({@link AkBoards#AK4}), false for the lattice. The stock has the board when the adaptive value (default "3")
     * compares as a string to "4" or more (FeatureSupportUtils.A_AUTO_FOCUS_UI). Then the image type (default "0") says which: "1" =
     * ak4_30w, the lattice (Z9X G0082: 5, 1), any other = ak4_bg, the board (RS 20 G0063 .. G0089: 5 and no type). "2" is the Z9X HB's
     * ak4_30w_one_key (G0130: 5, 2), and without the board the stock draws ak2_two_bg: neither is measured, they keep the lattice.
     * {@code adaptive} / {@code image}: the values of the list, null when absent.
     */
    static boolean board(String adaptive, String image) {
        String a = adaptive != null ? adaptive.trim() : "3";
        String t = image != null ? image.trim() : "0";
        return a.compareTo("4") >= 0 && !"1".equals(t) && !"2".equals(t);
    }
}
