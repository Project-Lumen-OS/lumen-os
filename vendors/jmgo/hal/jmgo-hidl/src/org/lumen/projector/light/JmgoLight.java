// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.light;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.jmgo.light.DlpBrightness;
import org.lumen.jmgo.light.LightTable;
import org.lumen.jmgo.shark.SharkHidl;

/** The one light level of the app, by the table devices/&lt;code&gt;/hal/light.tsv: for the menu, for the screensaver and for the guard over the heat. */
public final class JmgoLight {
    private static final String TAG = "LumenJmgoLevel";

    private static boolean sAsked;
    private static DlpBrightness sLight;

    private JmgoLight() {}

    /** Null when the model has no table: then its light is never touched. Its calls belong on DlpLight.thread. */
    public static synchronized DlpBrightness get(Context c) {
        if (sAsked) return sLight;
        sAsked = true;
        Context app = c.getApplicationContext();
        try {
            LightTable table = LightTable.parse(JmgoTables.text(app, "light.tsv"));
            sLight = new DlpBrightness(new SharkHidl(), table, new FirstLight(app), SystemClock::sleep, m -> Log.i(TAG, m));
        } catch (Exception e) {
            Log.e(TAG, "no light level: " + e);
        }
        return sLight;
    }
}
