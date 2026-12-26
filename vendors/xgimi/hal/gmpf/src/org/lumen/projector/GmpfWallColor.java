// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.util.Log;

import org.lumen.projector.panel.WallColorEntry;
import org.lumen.projector.picture.ContrastHold;
import org.lumen.wallcolor.WallColor;
import org.lumen.wallcolor.WallColorStep;
import org.lumen.wallcolor.WallColorHal;

/**
 * The gmpf apps' part of the wall colour adaptation (apps/core/lumen-wallcolor), Z9X and HB alike: the four stock
 * calls through the shared clients (GmpfBase / Gmpf2Base) on the HAL thread, the vendor's focus events (already
 * registered by the app) routed to the module. Every call answers exactly once, also when the HAL is not connected
 * (the task is skipped) or the call throws, and each vendor answer is logged under the module's tag.
 */
public final class GmpfWallColor implements WallColorHal {
    private static final String TAG = WallColor.TAG;

    /** App.onCreate: the module with this HAL. */
    public static void install(Context app) {
        WallColor.install(app, new GmpfWallColor());
        if (WallColor.available(app)) WallColorEntry.enter(WallColor::open);
        Hal.addFocusEventListener(WallColor::onFocusEvent);
    }

    @Override public void call(WallColorStep c, Done done) {
        boolean queued = Hal.runDelayed((g, g2) -> {
            boolean ok = false;
            try {
                switch (c) {
                    case AE_OFF:
                        Log.i(TAG, "setAEOnOff(false) = " + g2.setAutoExposure(false));
                        ok = true;
                        break;
                    case START:
                        ok = g.startAutoColor();
                        Log.i(TAG, "startAutoColor() = " + ok);
                        break;
                    case USE_MATCHED:
                        ok = g.useAutoColorMatched();
                        Log.i(TAG, "setAutoColorCalibration() = " + ok);
                        break;
                    default:
                        ok = g.useAutoColorOriginal();
                        Log.i(TAG, "setAutoColorDefault() = " + ok);
                }
                // the vendor's DB_OFF:setAC: the dynamic black on screen is the one the user's option Same contrast and
                // DBLE everywhere holds now, so no check turns it back on over the wall colour (AC_OFF:setDBon)
                if (c != WallColorStep.AE_OFF) ContrastHold.mutex(g, g2);
            } catch (Exception e) {
                Log.w(TAG, c + " failed: " + e);
            } finally {
                done.done(ok);
            }
        }, 0, () -> {
            Log.w(TAG, c + " skipped: the HAL is not connected");
            done.done(false);
        });
        if (!queued) {
            Log.w(TAG, c + " not sent: no HAL controller");
            done.done(false);
        }
    }
}
