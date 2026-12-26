// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.light;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.jmgo.light.DlpBrightness;
import org.lumen.jmgo.light.LightTable;
import org.lumen.jmgo.shark.SharkHidl;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** The one light level of the app, for the menu and for the screensaver. */
public final class JmgoLight {
    private static final String TAG = "LumenJmgoLevel";
    /** The table of the model: devices/&lt;code&gt;/hal/light.tsv. */
    private static final String TABLE = "lumen_jmgo/light.tsv";

    private static boolean sAsked;
    private static DlpBrightness sLight;

    private JmgoLight() {}

    /** Null when the model has no table: then its light is never touched. Its calls belong on DlpLight.thread. */
    public static synchronized DlpBrightness get(Context c) {
        if (sAsked) return sLight;
        sAsked = true;
        Context app = c.getApplicationContext();
        try (InputStream in = app.getAssets().open(TABLE)) {
            LightTable table = LightTable.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            sLight = new DlpBrightness(new SharkHidl(), table, new FirstLight(app), SystemClock::sleep, m -> Log.i(TAG, m));
        } catch (Exception e) {
            Log.e(TAG, "no light level: " + e);
        }
        return sLight;
    }
}
