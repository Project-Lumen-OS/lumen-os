// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.PowerManager;
import android.util.Log;

import org.lumen.projector.R;
import org.lumen.projector.ui.Notify;
import org.lumen.projector.Ui;

/**
 * HB beta6: tell the user WHY the projector will not sleep fully (real STR) while a {@link StrGate} blocker
 * holds: in lamp-only standby the SoC stays on and the fans keep running, which looks like a fault. Shown as a
 * small notice (Notify, no vendor call):
 * <ul>
 * <li>when the power menu opens ({@link #powerMenu}: its Sleep would not sleep fully);</li>
 * <li>once per connection when a USB host appears (USB_STATE), the most common blocker (a computer on the cable).</li>
 * </ul>
 * Never inside a standby (the lamp is off, nobody sees it) and never with the screen off.
 */
public final class StrNotice {
    private static final String TAG = "LumenStrNotice";
    /** The menu comes up first. */
    static final long MENU_DELAY_MS = 300;

    private static boolean sUsbShown;

    private StrNotice() {}

    static int textRes(StrNoticeKind k) {
        switch (k) {
            case USB: return R.string.hb_str_blocked_usb;
            case UPDATE: return R.string.hb_str_blocked_update;
            case UPDATE_CHECK: return R.string.hb_str_blocked_update_check;
            default: return R.string.hb_str_blocked_off;
        }
    }

    /** From App.startModules (main thread). */
    public static void install(Context app) {
        try {
            app.registerReceiver(new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) { onUsbState(c.getApplicationContext()); }
            }, StrGate.usbStateFilter(), Context.RECEIVER_EXPORTED);
        } catch (Throwable t) {
            Log.w(TAG, "install: " + t);
        }
    }

    private static void onUsbState(Context app) {
        StrNoticeKind k = StrNoticeRules.kind(StrGate.blocker(app));
        boolean due = StrNoticeRules.usbNoticeDue(k, sUsbShown);
        sUsbShown = k == StrNoticeKind.USB;
        if (due) show(app, k, "usb connected");
    }

    /** The power key opens the power menu (StandbySleep, main thread): the notice follows it. */
    public static void powerMenu(Context app) {
        Ui.main().postDelayed(() -> {
            StrNoticeKind k = StrNoticeRules.kind(StrGate.blocker(app));
            if (k != null) show(app, k, "power menu");
        }, MENU_DELAY_MS);
    }

    private static void show(Context app, StrNoticeKind k, String why) {
        try {
            if (StandbyState.isActive()) return;                      // lamp off: nobody sees it
            PowerManager pm = app.getSystemService(PowerManager.class);
            if (pm != null && !pm.isInteractive()) return;
            Log.i(TAG, why + ": " + k);
            Notify.show(app, app.getString(R.string.hb_str_blocked_title), app.getString(textRes(k)));
        } catch (Throwable t) {
            Log.w(TAG, "show: " + t);
        }
    }
}
