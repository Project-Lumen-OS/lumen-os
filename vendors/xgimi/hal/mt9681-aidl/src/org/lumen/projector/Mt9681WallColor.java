// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.util.Log;

import org.lumen.projector.hal.FocusEvents;
import org.lumen.projector.hal.HalThread;
import org.lumen.wallcolor.WallColor;
import org.lumen.wallcolor.WallColorHal;
import org.lumen.wallcolor.WallColorStep;

/**
 * The X50 family's part of the wall colour adaptation (apps/core/lumen-wallcolor): the four stock calls on the lumen-hal
 * thread; before the start the process's focus callback is registered again (stock ProjectorFocusManagerWrapper; the
 * app's start registered it already, FocusEvents), whose wall colour events go to the module. Each vendor answer is logged under the module's tag.
 */
final class Mt9681WallColor implements WallColorHal {
    private static final String TAG = WallColor.TAG;

    @Override public void call(WallColorStep c, Done done) {
        HalThread.post("wall colour " + c, g -> {
            boolean ok = false;
            try {
                switch (c) {
                    case AE_OFF:
                        Log.i(TAG, "setAEOnOff(false) = " + g.wall.autoExposureOff());
                        ok = true;
                        break;
                    case START:
                        // the process's one focus sink (FocusEvents): wall colour messages and the autofocus card
                        Log.i(TAG, "setFocusCallback = " + g.events.focusCallbackSet(FocusEvents::onEvent));
                        ok = g.wall.autoColorStart();
                        Log.i(TAG, "startAutoColor() = " + ok);
                        break;
                    case USE_MATCHED:
                        ok = g.wall.autoColorMatched();
                        Log.i(TAG, "setAutoColorCalibration() = " + ok);
                        break;
                    default:
                        ok = g.wall.autoColorOriginal();
                        Log.i(TAG, "setAutoColorDefault() = " + ok);
                }
            } catch (Exception e) {
                Log.w(TAG, c + " failed: " + e);
            } finally {
                done.done(ok);
            }
        });
    }
}
