// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/**
 * Where a Lumen notice is drawn ({@link ToastRule}): the system uid keeps the toast, an app that may draw
 * overlays (the gmpf projector app) gets the overlay card, an app without that right has the toast on its own screen and
 * the system's words from anywhere else; the card's time is the toast's. What shows is NoticeTest (Robolectric).
 */
final class ToastRuleTest {
    private static void eq(String what, Object want, Object got) {
        assertWithMessage(what).that(got).isEqualTo(want);
    }

    @Test void whoDrawsIt() {
        // the system uid (MT9681 projectors' app, sharedUserId android.uid.system): the system shows its toast from anywhere
        eq("system uid keeps the toast", ToastRule.Way.TOAST, ToastRule.way(1000, true, false));
        eq("system uid without overlay right keeps the toast", ToastRule.Way.TOAST, ToastRule.way(1000, false, false));
        eq("system uid of another user keeps the toast", ToastRule.Way.TOAST, ToastRule.way(10 * 100_000 + 1000, true, false));
        eq("phone uid keeps the toast", ToastRule.Way.TOAST, ToastRule.way(1001, true, false));
        eq("root keeps the toast", ToastRule.Way.TOAST, ToastRule.way(0, true, false));
        // org.lumen.projector on a test Z9X: uid 10054, platform signed, SYSTEM_ALERT_WINDOW
        eq("gmpf projector app gets the card", ToastRule.Way.CARD, ToastRule.way(10054, true, false));
        eq("app of another user gets the card", ToastRule.Way.CARD, ToastRule.way(10 * 100_000 + 10054, true, false));
        eq("first app uid gets the card", ToastRule.Way.CARD, ToastRule.way(10_000, true, false));
        eq("bluetooth uid is no system toast", ToastRule.Way.CARD, ToastRule.way(1002, true, false));
        eq("uid 1000 of user 1 is the system", true, ToastRule.systemToast(100_000 + 1000));
        eq("root of user 1 is no system caller", false, ToastRule.systemToast(100_000));
        // a normal app (Lumen Files): the toast on its own screen, the system's words from anywhere else
        eq("app without overlay right keeps the toast on its screen", ToastRule.Way.TOAST, ToastRule.way(10077, false, true));
        eq("app without overlay right and without a screen", ToastRule.Way.TEXT, ToastRule.way(10077, false, false));
    }

    @Test void howLong() {
        eq("short = Toast.LENGTH_SHORT as the system holds it", 2_000L, ToastRule.ms(false));
        eq("long = Toast.LENGTH_LONG as the system holds it", 3_500L, ToastRule.ms(true));
    }

    @Test void whoTakesTheTouches() {
        eq("trusted overlay lets touches through", false, org.lumen.ui.theme.OverlayRule.touchable(true));
        eq("untrusted card takes its own touches (else drawn at 0.8)", true,
                org.lumen.ui.theme.OverlayRule.touchable(false));
    }
}
