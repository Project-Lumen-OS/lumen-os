// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

/** AfTips against stock AutoFocusingTipsHelper / AutoFocusingTipsDialog (X50 SystemUI_release_838, focus/unfelt). */
public final class AfTipsTest {
    private static int pass, fail;

    private static void ok(String what, boolean good) {
        if (good) pass++;
        else {
            fail++;
            System.out.println("FAIL " + what);
        }
    }

    private static String s(int type, String value) {
        return AfTips.step(type, value).toString();
    }

    public static void main(String[] a) {
        // cmd 1: show; imgID 1 the pill, 0 the layer alone, any other image nothing (Value336.getValidImgIdList)
        ok("show with the pill", s(336, "{\"imgID\":1,\"cmd\":1,\"dust_percent\":0}").equals("SHOW pill alpha 0"));
        ok("show, the layer alone", s(336, "{\"imgID\":0,\"cmd\":1,\"dust_percent\":40}").equals("SHOW layer alpha 102"));
        ok("show of another image: nothing", s(336, "{\"imgID\":2,\"cmd\":1,\"dust_percent\":0}").equals("NONE"));
        ok("show without an image: nothing", s(336, "{\"cmd\":1,\"dust_percent\":0}").equals("NONE"));
        ok("show without dust: alpha 0", s(336, "{\"cmd\": 1, \"imgID\": 1}").equals("SHOW pill alpha 0"));
        // cmd 2: the layer; cmd 0: away; any other cmd or no cmd: nothing
        ok("alpha 100 % = 255", s(336, "{\"imgID\":1,\"cmd\":2,\"dust_percent\":100}").equals("ALPHA 255"));
        ok("alpha clamped above", s(336, "{\"cmd\":2,\"dust_percent\":250}").equals("ALPHA 255"));
        ok("alpha clamped below", s(336, "{\"cmd\":2,\"dust_percent\":-5}").equals("ALPHA 0"));
        ok("cancel", s(336, "{\"imgID\":1,\"cmd\":0,\"dust_percent\":0}").equals("CANCEL"));
        ok("unknown cmd: nothing", s(336, "{\"imgID\":1,\"cmd\":3}").equals("NONE"));
        ok("no json: nothing", s(336, "x").equals("NONE") && s(336, null).equals("NONE") && s(336, "").equals("NONE"));
        ok("a number as a string (Gson reads it)", s(336, "{\"imgID\":\"1\",\"cmd\":\"1\"}").equals("SHOW pill alpha 0"));
        ok("another event: nothing", s(335, "{\"imgID\":1,\"cmd\":1}").equals("NONE") && s(8, "").equals("NONE"));
        // stock (coerceIn(p, 0, 100) * 255) / 100, integer division
        ok("alpha steps", AfTips.alpha(0) == 0 && AfTips.alpha(1) == 2 && AfTips.alpha(50) == 127 && AfTips.alpha(99) == 252
                && AfTips.alpha(100) == 255);
        ok("stock pill colour -12160769", AfTips.PILL_COLOR == -12160769);
        ok("stock 30 s auto cancel", AfTips.AUTO_CANCEL_MS == 30_000);
        System.out.println("AfTipsTest: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
