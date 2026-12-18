// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.lumen.projector.hal.ColorSpace;

/**
 * The colour space tokens of the professional picture page's control (FamilyColorSpace, Lumen Core's capability
 * "colorspace") and the vendor's numbering of them (GMPF 111 / 112: 4 Native, 1 BT.2020, 7 Adobe RGB, 2 DCI-P3,
 * 3 Rec.709), in the order of ProPicture.CS_ORDER and with the menu's gamut tokens (menu.json picture.gamut). Plain
 * Java, host tested (test/colorspace).
 */
final class ColorSpaceTokens {
    static final ColorSpace[] ORDER = {ColorSpace.NATIVE, ColorSpace.BT2020, ColorSpace.ADOBE_RGB, ColorSpace.DCI_P3,
            ColorSpace.REC709};
    static final List<String> TOKENS = Collections.unmodifiableList(Arrays.asList("native", "bt2020", "adobe", "p3", "bt709"));

    private ColorSpaceTokens() {}

    /** The vendor's colour space for a token, null = not one of the five. */
    static ColorSpace of(String token) {
        int i = TOKENS.indexOf(token);
        return i < 0 ? null : ORDER[i];
    }

    /** The token of a vendor value (GMPF 111), null = not one of the five. */
    static String token(int wire) {
        for (int i = 0; i < ORDER.length; i++) if (ORDER[i].wire == wire) return TOKENS.get(i);
        return null;
    }
}
