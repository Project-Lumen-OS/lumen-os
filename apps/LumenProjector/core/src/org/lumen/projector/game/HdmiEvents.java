// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import android.content.Context;
import android.content.Intent;
import android.util.Log;

import org.lumen.hdmi.InputWindow;

/**
 * What an HDMI_EVENT of org.lumen.tvinput does on the gmpf families (game/HdmiEventReceiver through Family.hdmiEvent):
 * "session": one of tvinput's HdmiSessions got (active) or lost its HDMI hardware, i.e. a TvView started / stopped
 * showing that HDMI port. Main thread; hands over to StandbyController (v6.5: a session that starts during the
 * lamp-only standby never wakes it: the black screen comes back and the lamp stays off), lumen-hdmi InputWindow (the
 * vendor source switch, and everything that follows the port on screen) and GameProfile.
 */
public final class HdmiEvents {
    private HdmiEvents() {}

    public static void onEvent(Context ctx, Intent intent) {
        // v6.5: during the lamp-only standby an HDMI session is covered again, never a wake
        try {
            org.lumen.projector.power.StandbyController.onHdmiEvent(intent.getIntExtra("port", -1),
                    intent.getBooleanExtra("active", false), intent.getStringExtra("reason"));
        } catch (Throwable t) {
            Log.w("LumenGame", "standby HDMI event: " + t);
        }
        if ("session".equals(intent.getStringExtra("reason"))) {
            InputWindow.get().onSession(intent.getIntExtra("port", -1), intent.getBooleanExtra("active", false));
        }
        GameProfile.onHdmiEvent(ctx, intent);
    }
}
