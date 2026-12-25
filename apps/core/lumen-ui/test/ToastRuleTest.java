// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui;

import org.lumen.testkit.Check;

/**
 * Host checks of where a Lumen notice is drawn ({@link ToastRule}): the system uid keeps the toast, an app that may draw
 * overlays (the gmpf projector app) gets the overlay card, an app without that right has the toast on its own screen and
 * the system's words from anywhere else; the card's time is the toast's. What shows is NoticeTest (Robolectric).
 */
public final class ToastRuleTest {
    private static Check c;

    public static void main(String[] a) {
        c = new Check("lumen-ui ToastRuleTest");
        way();
        times();
        colour();
        c.done();
    }

    static void way() {
        // the system uid (X50 family's app, sharedUserId android.uid.system): the system shows its toast from anywhere
        c.eq("system uid keeps the toast", ToastRule.Way.TOAST, ToastRule.way(1000, true, false));
        c.eq("system uid without overlay right keeps the toast", ToastRule.Way.TOAST, ToastRule.way(1000, false, false));
        c.eq("system uid of another user keeps the toast", ToastRule.Way.TOAST, ToastRule.way(10 * 100_000 + 1000, true, false));
        c.eq("phone uid keeps the toast", ToastRule.Way.TOAST, ToastRule.way(1001, true, false));
        c.eq("root keeps the toast", ToastRule.Way.TOAST, ToastRule.way(0, true, false));
        // org.lumen.projector on a test Z9X: uid 10054, platform signed, SYSTEM_ALERT_WINDOW
        c.eq("gmpf projector app gets the card", ToastRule.Way.CARD, ToastRule.way(10054, true, false));
        c.eq("app of another user gets the card", ToastRule.Way.CARD, ToastRule.way(10 * 100_000 + 10054, true, false));
        c.eq("first app uid gets the card", ToastRule.Way.CARD, ToastRule.way(10_000, true, false));
        c.eq("bluetooth uid is no system toast", ToastRule.Way.CARD, ToastRule.way(1002, true, false));
        c.eq("uid 1000 of user 1 is the system", true, ToastRule.systemToast(100_000 + 1000));
        c.eq("root of user 1 is no system caller", false, ToastRule.systemToast(100_000));
        // a normal app (Lumen Files): the toast on its own screen, the system's words from anywhere else
        c.eq("app without overlay right keeps the toast on its screen", ToastRule.Way.TOAST, ToastRule.way(10077, false, true));
        c.eq("app without overlay right and without a screen", ToastRule.Way.TEXT, ToastRule.way(10077, false, false));
    }

    static void times() {
        c.eq("short = Toast.LENGTH_SHORT as the system holds it", 2_000L, ToastRule.ms(false));
        c.eq("long = Toast.LENGTH_LONG as the system holds it", 3_500L, ToastRule.ms(true));
    }

    static void colour() {
        c.eq("trusted overlay lets touches through", false, org.lumen.ui.theme.OverlayRule.touchable(true));
        c.eq("untrusted card takes its own touches (else drawn at 0.8)", true,
                org.lumen.ui.theme.OverlayRule.touchable(false));
    }
}
