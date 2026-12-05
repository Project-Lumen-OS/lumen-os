// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.util.Log;
import android.view.KeyEvent;

import org.lumen.menu.BootKeys;
import org.lumen.menu.PowerPress;
import org.lumen.projector.panel.Halt;
import org.lumen.projector.panel.MenuController;
import org.lumen.projector.panel.PowerKeyPrefs;
import org.lumen.projector.panel.PowerMenu;
import org.lumen.projector.power.SleepAlarm;

/**
 * The remote power key of the X50 family (KEYCODE_STB_POWER from KeyReceiver: the XGIMI BT remotes' own power keys,
 * devices/g0111/image/x50_power_keys.py REMOTE): the shared rule of lumen-menu PowerPress (the user's setting
 * PowerKeyPrefs: a short press opens the power menu as stock or sleeps, the hold does the other) over the app's one
 * LampOff, and the stock power menu (lumen-menu PowerMenu in the quick menu's host; a short press while it is open
 * powers off, as stock). Sleep is the stock power key press (Standby); Power off and Restart are Android's own (Halt; stock
 * PowerUtils reboot starts the system reboot screen, its vendor environment writes are not sent). Main thread.
 */
final class X50Power implements PowerMenu.Power {
    private static PowerPress sPress;
    private static PowerMenu sMenu;
    private static MenuController sMenuOf;

    private final Context app;

    private X50Power(Context app) {
        this.app = app;
    }

    private static final Handler sMain = new Handler(Looper.getMainLooper());
    /** The running light check of the last wake, null when none runs. */
    private static Runnable sLightCheck;

    private static PowerPress press(Context c) {
        if (sPress == null) {
            Context app = c.getApplicationContext();
            sPress = new PowerPress(X50LampOff.get(c), () -> PowerKeyPrefs.choice(app), () -> sMenu != null && sMenu.isShowing());
        }
        return sPress;
    }

    /** One event of the remote power key. */
    static void key(Context c, KeyEvent e, boolean beganAsleep) {
        PowerPress p = press(c);
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
            String boot = BootKeys.refuse(SystemProperties.get(BootKeys.BOOT_COMPLETED, ""), SystemProperties.get(BootKeys.BOOTANIM, ""));
            if (boot != null) {                  // the start: stock drops every key; the press stays unarmed in PowerPress
                Log.i(App.TAG, "remote power key ignored: " + boot);
                return;
            }
        }
        if (p.isAsleep() && c.getSystemService(PowerManager.class).isInteractive()) onScreenOn(c);   // SCREEN_ON still queued
        switch (sPress.on(e.getAction() == KeyEvent.ACTION_DOWN, e.getRepeatCount(), e.getDownTime(), e.getEventTime(),
                e.isCanceled(), beganAsleep)) {
            case MENU:
                Log.i(App.TAG, "remote power key: power menu");
                menu(c);
                return;
            case SLEEP:
                Standby.press("remote power key", null);
                return;
            case POWER_OFF:
                if (sMenu == null || !sMenu.powerOffNow("remote power key again")) Log.i(App.TAG, "remote power key: menu gone");
                return;
            case RELIGHT:
                Log.i(App.TAG, "remote power key: the light back (turn off screen ends)");
                return;
            default:
        }
    }

    /** Android went to sleep (App SCREEN_OFF): every press belongs to the coming wake (stock mSystemActive false). */
    static void onScreenOff(Context c) {
        if (sLightCheck != null) sMain.removeCallbacks(sLightCheck);
        sLightCheck = null;
        press(c).onSleep();
    }

    /**
     * Android woke (App SCREEN_ON): the stock light checks of the wake (the stock window manager's checkWakeUpStatus, one a
     * second from 1 s on); until one reads the light on, or 7 s, the power key does nothing.
     */
    static void onScreenOn(Context c) {
        Context app = c.getApplicationContext();
        press(app).onWake(SystemClock.uptimeMillis());
        if (sLightCheck != null) sMain.removeCallbacks(sLightCheck);
        Runnable check = new Runnable() {
            @Override public void run() {
                X50LampOff.readLight(app, on -> {
                    if (sLightCheck != this) return;
                    long next = press(app).lightCheck(SystemClock.uptimeMillis(), on);
                    if (next > 0) {
                        sMain.postDelayed(this, next);
                        return;
                    }
                    sLightCheck = null;
                    Log.i(App.TAG, "remote power key: the wake is over (light " + (on ? "on" : "not read on, last check") + ")");
                });
            }
        };
        sLightCheck = check;
        sMain.postDelayed(check, PowerPress.WAKE_CHECK_MS);
    }

    /** The power menu, built again with the quick menu (a locale change builds a new one). */
    static void menu(Context c) {
        Context app = c.getApplicationContext();
        MenuController m = X50Menu.get(app);
        if (sMenu == null || sMenuOf != m) {
            sMenu = new PowerMenu(app, m, new X50Power(app));
            sMenuOf = m;
        }
        if (!sMenu.show()) Log.i(App.TAG, "power menu: not shown (the host refused it)");
    }

    /** Sleep: the stock power key press (Standby), what stock 关机 does. */
    @Override public void sleep() {
        Standby.press("power menu sleep", null);
    }

    @Override public boolean timerRunning() {
        return SleepAlarm.minutesLeft(app) > 0;
    }

    /** Power off: Android's shutdown (Halt), as Settings > Power off; never the power key, which only sleeps. */
    @Override public void powerOff() {
        halt(false);
    }

    @Override public void restart() {
        halt(true);
    }

    private void halt(boolean reboot) {
        new Thread(() -> {
            try {
                if (reboot) Halt.restart(app, "power menu");                // blocks
                else Halt.powerOff(app, "power menu");
            } catch (Throwable t) {
                Log.e(App.TAG, "power menu " + (reboot ? "restart" : "power off") + ": " + t);
            }
        }, "x50-halt").start();
    }
}
