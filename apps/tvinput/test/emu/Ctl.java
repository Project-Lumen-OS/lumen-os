// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.plugtipcheck;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * Control of the emulator check (never shipped):
 *   am broadcast -n org.lumen.plugtipcheck/.Ctl --es how show --es id HW1     the tip of a plug on HDMI 1
 *   am broadcast -n org.lumen.plugtipcheck/.Ctl --es how locale --es l ar-EG  the system language (TV settings path)
 * The switch at the end of the tip is a log line "SWITCH <input id>" (tag PlugTipCheck).
 */
public final class Ctl extends BroadcastReceiver {
    static final String TAG = "PlugTipCheck";
    static final String PREFIX = "org.lumen.tvinput/.HdmiInputService/";

    @Override public void onReceive(Context c, Intent i) {
        String how = String.valueOf(i.getStringExtra("how"));
        if ("locale".equals(how)) {
            String tag = i.getStringExtra("l");
            try {
                Class.forName("com.android.internal.app.LocalePicker").getMethod("updateLocales", android.os.LocaleList.class)
                        .invoke(null, android.os.LocaleList.forLanguageTags(tag));
                Log.i(TAG, "system locale " + tag);
            } catch (Throwable t) {
                Log.e(TAG, "system locale " + tag, t);
            }
            return;
        }
        if ("show".equals(how)) {
            String id = PREFIX + i.getStringExtra("id");
            org.lumen.tvinput.PlugTipCheckBridge.show(c.getApplicationContext(), id,
                    s -> Log.i(TAG, "SWITCH " + s));
        }
    }
}
