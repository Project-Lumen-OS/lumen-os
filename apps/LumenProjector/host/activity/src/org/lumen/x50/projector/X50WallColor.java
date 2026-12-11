// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.util.Log;

import org.lumen.wallcolor.WallColor;
import org.lumen.wallcolor.WallColorStep;
import org.lumen.wallcolor.WallColorHal;

/**
 * The X50 family's part of the wall colour adaptation (apps/core/lumen-wallcolor): the four stock calls on the lumen-hal
 * thread; before the start the process's focus callback is registered again (stock ProjectorFocusManagerWrapper; the
 * app's start registered it already, X50FocusEvents), whose wall colour events go to the module. Each vendor answer is logged under the module's tag.
 */
final class X50WallColor implements WallColorHal {
    private static final String TAG = WallColor.TAG;

    @Override public void call(WallColorStep c, Done done) {
        HalThread.post("wall colour " + c, g -> {
            boolean ok = false;
            try {
                switch (c) {
                    case AE_OFF:
                        Log.i(TAG, "setAEOnOff(false) = " + g.autoExposureOff());
                        ok = true;
                        break;
                    case START:
                        // the process's one focus sink (X50FocusEvents): wall colour messages and the autofocus card
                        Log.i(TAG, "setFocusCallback = " + g.focusCallbackSet(X50FocusEvents::onEvent));
                        ok = g.autoColorStart();
                        Log.i(TAG, "startAutoColor() = " + ok);
                        break;
                    case USE_MATCHED:
                        ok = g.autoColorMatched();
                        Log.i(TAG, "setAutoColorCalibration() = " + ok);
                        break;
                    default:
                        ok = g.autoColorOriginal();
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
