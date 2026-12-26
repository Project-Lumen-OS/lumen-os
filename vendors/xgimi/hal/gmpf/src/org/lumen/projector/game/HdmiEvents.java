// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import android.content.Context;
import android.content.Intent;
import android.util.Log;

import org.lumen.hdmi.InputWindow;
import org.lumen.projector.power.StandbyWatch;

/**
 * What an HDMI_EVENT of org.lumen.tvinput does on the gmpf families (game/HdmiEventReceiver through Family.hdmiEvent), on the main
 * thread. "session": one of its HdmiSessions got (active) or lost its HDMI hardware, i.e. a TvView started / stopped showing that
 * HDMI port; lumen-hdmi InputWindow switches the vendor's source, and everything that follows the port on screen hears of it there.
 * StandbyWatch comes before it: a session that starts during the lamp-only standby never wakes it, the black screen comes back
 * and the lamp stays off. Every other event is a CEC device that came or went: the game mode looks for a console again.
 */
public final class HdmiEvents {
    private HdmiEvents() {}

    public static void onEvent(Context ctx, Intent intent) {
        // v6.5: during the lamp-only standby an HDMI session is covered again, never a wake
        try {
            StandbyWatch.onHdmiEvent(intent.getIntExtra("port", -1),
                    intent.getBooleanExtra("active", false), intent.getStringExtra("reason"));
        } catch (Throwable t) {
            Log.w("LumenGame", "standby HDMI event: " + t);
        }
        if ("session".equals(intent.getStringExtra("reason"))) {
            InputWindow.get().onSession(intent.getIntExtra("port", -1), intent.getBooleanExtra("active", false));
        } else {
            GmpfGame.devicesChanged();
        }
    }
}
