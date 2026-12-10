// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

import android.app.Application;
import android.content.Context;
import android.os.SystemProperties;
import android.util.Log;

import org.lumen.hal.GmpfModel;

/**
 * Process start (persistent: during boot). On the Lumen X50 family image of this model the watch starts; on another
 * model the picture stays covered (ForeignBlank); anything else leaves the app idle (Device.fit).
 */
public final class App extends Application {
    private static final String TAG = "LumenEye";

    @Override public void onCreate() {
        super.onCreate();
        start(this, fit());
    }

    /** The one switch on Device.fit (App, BootReceiver). */
    static void start(Context c, Fit f) {
        switch (f) {
            case OWN:
                Watch.start(c);
                break;
            case FOREIGN:
                Log.e(TAG, "image for " + SystemProperties.get("ro.lumen.device", "") + " on model " + bootModel()
                        + ": eye protection cannot work here");
                ForeignBlank.start(c);
                break;
            default:
                Log.w(TAG, "not the Lumen X50 image (ro.lumen.device " + SystemProperties.get("ro.lumen.device", "")
                        + ", ro.boot.xgimi.modelname " + bootModel() + "): idle");
        }
    }

    static Fit fit() {
        return Device.fit(SystemProperties.get("ro.lumen.device", ""), bootModel(),
                SystemProperties.get("ro.xgimi.modelname", ""));
    }

    /** The model row of this unit (null on another model: Device.fit is then not OWN and no Watch runs). */
    static GmpfModel model() {
        return GmpfModel.of(SystemProperties.get("ro.lumen.device", ""), bootModel(),
                SystemProperties.get("ro.xgimi.modelname", ""));
    }

    /** ro.boot.xgimi.modelname: picks the stock interface hash of the model (org.lumen.hal.GmpfModel). */
    static String bootModel() {
        return SystemProperties.get("ro.boot.xgimi.modelname", "");
    }
}
