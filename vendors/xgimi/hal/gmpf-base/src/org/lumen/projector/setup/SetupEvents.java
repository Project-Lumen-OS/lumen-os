// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.setup;

import android.content.Context;

import org.lumen.projector.Hal;

/**
 * What Lumen Setup and Lumen Home hear of the projector's hardware on the gmpf families and the Play 6 ({@link SetupState}): a
 * new connection to the vendor ("hal"), an autofocus that starts or ends ("af"), a keystone ("kst").
 */
public final class SetupEvents {
    /** The focus events of an autofocus that starts (4, 8, 333-335) and ends (2, 5). */
    private static final int[] AF_EVENTS = {2, 4, 5, 8, 333, 334, 335};

    /** The HAL session notes that the autofocus is busy right after its listeners, so its state is read a little later. */
    private static final long AF_STATE_MS = 150;

    private static volatile Context sApp;

    private SetupEvents() {}

    /** The app's start, once, before the HAL connects. */
    public static synchronized void install(Context ctx) {
        if (sApp != null) return;
        final Context app = ctx.getApplicationContext();
        sApp = app;
        Hal.addConnectedListener(() -> tell(app, "hal", 0));
        Hal.addFocusEventListener((type, value) -> {
            for (int t : AF_EVENTS) if (t == type) tell(app, "af", AF_STATE_MS);
        });
    }

    /** An auto keystone starts or ends; nobody hears of it before {@link #install}. */
    public static void kst(Context ctx) { if (sApp != null) tell(ctx.getApplicationContext(), "kst", 0); }

    private static void tell(Context app, String what, long inMs) {
        SetupState.worker().postDelayed(() -> SetupState.send(app, what, SetupBridgeProvider.halBundle(app, false)), inMs);
    }
}
