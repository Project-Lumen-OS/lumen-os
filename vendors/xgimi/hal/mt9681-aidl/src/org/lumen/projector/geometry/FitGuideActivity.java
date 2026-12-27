// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;

import org.lumen.projector.Mt9681Parts;
import org.lumen.projector.ak.CurtainAlignView;
import org.lumen.projector.eye.EyeCover;
import org.lumen.projector.hal.GeometryGmpf;
import org.lumen.projector.hal.HalThread;
import org.lumen.projector.model.Unit;
import org.lumen.projector.panel.MenuHost;
import org.lumen.projector.ui.ToolActivity;

/**
 * The hint window of the screen fit ({@link CurtainAlignView}, stock AuxiliaryCurtainAlignDialog): the vendor asks for it in the middle of a
 * fit (focus event 105), and the MIRA trees open it by their own row. Its calls are those of the stock: 15(2, false) when it comes,
 * 15(0, false) when it goes, and after OK 53(12). An activity, so the cover of the eye protection comes over it; what hides it ends it.
 */
public final class FitGuideActivity extends ToolActivity {
    private boolean open;
    /** The user has the keystone after a move on, so its end is owed: a pause of one that is off must not switch it on. "lumen-hal". */
    private boolean paused;

    /** Any thread. */
    public static void open(Context app) {
        if (EyeCover.allows(app, "the hint of the screen fit")) Mt9681Parts.show(app, new Intent(app, FitGuideActivity.class));
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!Unit.known() || !EyeCover.allows(this, "the hint of the screen fit")) {
            finish();
            return;
        }
        setContentView(new CurtainAlignView(this, () -> close(true), () -> close(false)));
        open = true;
        HalThread.post("screen fit hint", g -> {
            boolean on = GeometryOwed.moveAkPaused() || g.geometry.moveAk();
            paused = on && GeometryOwed.pauseMoveAk(GeometryOwed.MOVE_AK);
            if (paused || !on) g.geometry.moveAkTriggerSet(false);
        });
    }

    private void close(boolean goOn) {
        if (!open) return;
        open = false;
        finish();
        HalThread.post("screen fit hint", g -> {
            try {
                if (paused) GeometryOwed.resumeMoveAk(GeometryOwed.MOVE_AK, g.geometry::moveAkTriggerReset);
                else g.geometry.moveAkTriggerReset();
            } finally {
                if (goOn) MenuHost.halThread().execute(FitGuideActivity::goOn);
            }
        });
    }

    /** On the thread of the menu, as every auto keystone: the vendor waits for the steps that "lumen-hal" acknowledges. */
    private static void goOn() {
        try {
            Log.i(Unit.TAG, "the screen fit goes on -> " + new GeometryGmpf().screenFit(GeometryHal.FIT_GO_ON));
        } catch (Exception e) {
            Log.w(Unit.TAG, "the screen fit does not go on: " + e);
        }
    }

    /** The gear is BACK here: the window never stays on a key that it ignores. */
    @Override public void onMenuKey(boolean held) { close(false); }

    @Override public boolean hidesMenu() { return true; }

    @Override protected void onPause() {
        super.onPause();
        close(false);
    }
}
