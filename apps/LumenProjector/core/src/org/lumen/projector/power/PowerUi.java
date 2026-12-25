// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.util.Log;
import android.view.KeyEvent;

import org.lumen.projector.Hal;

/**
 * The events of the power module on the families with a wake curtain ({@link CurtainSleep}): the display on and off, the
 * lamp-only standby, Android's shutdown, the vendor's focus events and every global key, each given to the power key, the
 * power actions, the sleep timer and the curtain. One part that fails never stops the others. Main thread.
 */
public final class PowerUi {
    private static final String TAG = "LumenPowerUi";
    /** GlobalKeyIntent extra: the press went down while the projector was asleep. */
    private static final String BEGAN_ASLEEP = "EXTRA_BEGAN_FROM_NON_INTERACTIVE";

    private static Context sApp;
    private static CurtainSleep sPath;

    private PowerUi() { }

    /** The family's start (process start), once. */
    public static void install(Context ctx, CurtainSleep path) {
        if (sApp != null) return;
        sApp = ctx.getApplicationContext();
        sPath = path;
        PowerActions.install(sApp, path);
        part("focus listener", () -> Hal.addFocusEventListener(PowerUi::onFocusEvent));
        part("shutdown curtain", PowerUi::watchShutdown);
    }

    /** SCREEN_OFF. */
    public static void onScreenOff() {
        part("key", () -> PowerKey.onScreenOff(sApp));
        part("curtain", () -> WakeCurtain.onScreenOff(sApp));
    }

    /** SCREEN_ON. */
    public static void onScreenOn() {
        part("key", () -> PowerKey.onScreenOn(sApp));
        part("curtain", WakeCurtain::onScreenOn);
        TimerFade.restoreVolume(sApp);
    }

    /** The lamp-only standby begins: as a SCREEN_OFF, but the next press wakes and is none of a wake already. */
    static void onStandbyEnter() {
        part("actions", PowerActions::finished);
        part("timer", SleepTimer::onScreenOff);
        part("curtain", () -> WakeCurtain.onScreenOff(sApp));
    }

    /** The lamp-only standby ended awake: as a SCREEN_ON, with the quick reveal of the curtain. */
    static void onStandbyExit() {
        part("key", () -> PowerKey.onScreenOn(sApp));
        part("curtain", WakeCurtain::onStandbyWake);
        TimerFade.restoreVolume(sApp);
    }

    /**
     * KeyReceiver, every global key: true when the standby or the power key took it. The first DOWN of any other key ends
     * a timer that fades out and lifts a curtain that is still up; the key then goes on.
     */
    public static boolean onGlobalKey(Context ctx, Intent intent, KeyEvent ev) {
        boolean power = ev.getKeyCode() == PowerKey.KEYCODE;
        try {
            if (sPath.standbyKey(ctx, ev)) return true;
            if (power) {
                PowerKey.on(ctx, ev, intent.getBooleanExtra(BEGAN_ASLEEP, false));
                return true;
            }
            if (ev.getAction() == KeyEvent.ACTION_DOWN && ev.getRepeatCount() == 0) somebodyIsThere("key " + ev.getKeyCode());
        } catch (Throwable t) {
            Log.w(TAG, "key " + ev.getKeyCode() + ": " + t);
        }
        return power;
    }

    /** Auto keystone and autofocus of the vendor: they need the light and a free picture. */
    static boolean needsLight(int type) {
        return type >= 105 && type <= 118 || type == 120 || type >= 333 && type <= 335 || type == 1003 || type == 1004;
    }

    private static void onFocusEvent(int type, String value) {
        part("focus event " + type, () -> {
            if (sPath.standbyEvent(type)) return;
            if (needsLight(type) && PowerActions.interactive(sApp)) somebodyIsThere("focus event " + type);
        });
    }

    private static void somebodyIsThere(String why) {
        if (SleepTimer.isEnding()) SleepTimer.keepWatching(why);
        else if (WakeCurtain.isShowing() && !WakeCurtain.isFadingToBlack() && !PowerActions.isBusy()) WakeCurtain.fastReveal();
    }

    /**
     * The curtain with the word mark over the framework's shutdown dialog (Settings, the updater, adb): not while the light
     * is off or a curtain is up. The broadcast is ordered: this returns at once and never delays the shutdown.
     */
    private static void watchShutdown() {
        sApp.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                part("shutdown curtain", () -> {
                    if (sPath.standbyAtShutdown(c) || WakeCurtain.isShowing() || !PowerActions.interactive(c)) return;
                    WakeCurtain.fadeToBlack(sApp, 150, true, false, null);
                });
            }
        }, new IntentFilter(Intent.ACTION_SHUTDOWN), Context.RECEIVER_EXPORTED);
    }

    private static void part(String what, Runnable r) {
        try {
            r.run();
        } catch (Throwable t) {
            Log.w(TAG, what + ": " + t);
        }
    }
}
