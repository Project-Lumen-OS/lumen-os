// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Plays an event of the vendor's guard over the heat, for nobody heats a projector to see whether it ends:
 *
 *   adb shell am broadcast -a org.lumen.projector.action.TEST_HEAT_EVENT -p org.lumen.projector --ei type 4 --es text HightPowernDown
 *
 * It takes the way of a real one, so with a word of the table the projector warns, counts and TURNS OFF, and with any other text nothing happens. Exported under
 * android.permission.DUMP: adb and the system have it, an app that somebody installs does not.
 */
public final class HeatTestReceiver extends BroadcastReceiver {
    public static final String ACTION = "org.lumen.projector.action.TEST_HEAT_EVENT";

    @Override public void onReceive(Context c, Intent i) {
        if (i == null || !ACTION.equals(i.getAction()) || !i.hasExtra("type") || !i.hasExtra("text")) return;
        HeatEnd.get(c).log().add("the next event is a test, by adb");
        HeatEvents.heard(i.getIntExtra("type", -1), i.getStringExtra("text"));
    }
}
