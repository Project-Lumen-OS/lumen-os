// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.dream;

import android.content.Context;
import android.content.SharedPreferences;

import org.lumen.projector.Hal;
import org.lumen.projector.Ui;
import org.lumen.projector.power.LevelLoan;
import org.lumen.projector.power.StandbyState;

/**
 * The light of the Play 6 during a screensaver: a loan of the light level, as the ambient light and the lens mode make one
 * ({@link LevelLoan}), with a mark of its own. No level is sent while the lamp is off: the mark stays, and the level goes back with the
 * next light or connection.
 */
public final class LoanedLight implements ScreensaverLight {
    private static final LevelLoan LOAN = new LevelLoan("LumenLamp");
    private static final String PREFS = "p6_screensaver";

    private final Context app;

    /** Process start: a level that a dead process left goes back with the first connection. */
    public LoanedLight(Context c) {
        app = c.getApplicationContext();
        Hal.addConnectedListener(() -> { if (!Screensaver.running()) giveBack(); });
    }

    private static SharedPreferences prefs(Context c) {
        return c.createDeviceProtectedStorageContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    @Override public void lower(int level, Runnable done) {
        boolean asked = !StandbyState.isActive() && Hal.run((g, g2) -> {
            if (Screensaver.running() && g.getScreenOn()) LOAN.dim(prefs(app), Hal.lampLevel(g), level);
            if (!Screensaver.running()) LOAN.giveBack(prefs(app), Hal.lampLevel(g), "over meanwhile");
            Ui.main().post(done);
        });
        if (!asked) done.run();
    }

    @Override public void giveBack() {
        if (!LevelLoan.owed(prefs(app))) return;
        Hal.run((g, g2) -> { if (g.getScreenOn()) LOAN.giveBack(prefs(app), Hal.lampLevel(g), "screensaver over"); });
    }
}
