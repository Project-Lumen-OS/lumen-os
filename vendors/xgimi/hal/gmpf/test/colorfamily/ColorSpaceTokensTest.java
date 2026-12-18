// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.projector.hal.ColorSpace;

public final class ColorSpaceTokensTest {
    private static int bad;

    private static void ok(String what, boolean c) {
        System.out.println((c ? "ok   " : "FAIL ") + what);
        if (!c) bad++;
    }

    public static void main(String[] a) {
        // the vendor's numbering (GMPF 112): 4 Native, 1 BT.2020, 7 Adobe RGB, 2 DCI-P3, 3 Rec.709
        ok("native is 4", ColorSpaceTokens.of("native") == ColorSpace.NATIVE && ColorSpace.NATIVE.wire == 4);
        ok("bt2020 is 1", ColorSpaceTokens.of("bt2020") == ColorSpace.BT2020 && ColorSpace.BT2020.wire == 1);
        ok("adobe is 7", ColorSpaceTokens.of("adobe") == ColorSpace.ADOBE_RGB && ColorSpace.ADOBE_RGB.wire == 7);
        ok("p3 is 2", ColorSpaceTokens.of("p3") == ColorSpace.DCI_P3 && ColorSpace.DCI_P3.wire == 2);
        ok("bt709 is 3", ColorSpaceTokens.of("bt709") == ColorSpace.REC709 && ColorSpace.REC709.wire == 3);
        ok("a token that is not one of the five is none", ColorSpaceTokens.of("srgb") == null && ColorSpaceTokens.of(null) == null
                && ColorSpaceTokens.of("") == null && ColorSpaceTokens.of("native_ext") == null);
        ok("read-back 4 is native", "native".equals(ColorSpaceTokens.token(4)));
        ok("read-back 1 is bt2020", "bt2020".equals(ColorSpaceTokens.token(1)));
        ok("read-back 7 is adobe", "adobe".equals(ColorSpaceTokens.token(7)));
        ok("read-back 2 is p3", "p3".equals(ColorSpaceTokens.token(2)));
        ok("read-back 3 is bt709", "bt709".equals(ColorSpaceTokens.token(3)));
        ok("read-back 0, 5, 6, 8 and -1 are none", ColorSpaceTokens.token(0) == null && ColorSpaceTokens.token(5) == null
                && ColorSpaceTokens.token(6) == null && ColorSpaceTokens.token(8) == null && ColorSpaceTokens.token(-1) == null);
        for (String t : ColorSpaceTokens.TOKENS) ok(t + " round trip", t.equals(ColorSpaceTokens.token(ColorSpaceTokens.of(t).wire)));
        ok("the five tokens in the page's order, the menu's gamut tokens",
                ColorSpaceTokens.TOKENS.toString().equals("[native, bt2020, adobe, p3, bt709]") && ColorSpaceTokens.ORDER.length == 5);
        if (bad > 0) { System.out.println("FAIL ColorSpaceTokensTest: " + bad); System.exit(1); }
        System.out.println("ok   ColorSpaceTokensTest");
    }
}
