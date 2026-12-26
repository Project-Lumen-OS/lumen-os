// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import org.lumen.projector.Ui;

/**
 * What the updater and the Store tell the projector app about an update: {@value #ACTION}, guarded by the signature permission
 * org.lumen.projector.permission.OTA_STATE. Extras, each optional: {@value #EXTRA_BUSY}, the update is at work
 * ({@link UpdateBusy}); {@value #EXTRA_REBOOT_WHEN_OFF}, a ready update asks for a restart in place of the next sleep, which only
 * some families have ({@link SleepPath#restartWhenOff}). The pages of the Store and of the updater offer the restart at once on every projector.
 */
public final class OtaStateReceiver extends BroadcastReceiver {
    static final String ACTION = "org.lumen.projector.action.OTA_STATE";
    static final String EXTRA_BUSY = "busy", EXTRA_REBOOT_WHEN_OFF = "reboot_when_off";

    @Override public void onReceive(Context c, Intent i) {
        if (i == null || !ACTION.equals(i.getAction())) return;
        Context app = c.getApplicationContext();
        if (i.hasExtra(EXTRA_BUSY)) UpdateBusy.tell(i.getBooleanExtra(EXTRA_BUSY, false));
        Boolean restart = i.hasExtra(EXTRA_REBOOT_WHEN_OFF) ? i.getBooleanExtra(EXTRA_REBOOT_WHEN_OFF, false) : null;
        Ui.main().post(() -> {
            SleepPath path = PowerActions.path();
            if (path == null) {
                if (restart != null) Log.w("LumenPower", "restart when turned off: the power key has not started yet");
                return;
            }
            if (restart != null && !path.restartWhenOff(app, restart)) Log.i("LumenPower", "restart when turned off: not on this projector, the update waits for a restart");
            path.updateState(app);
        });
    }
}
