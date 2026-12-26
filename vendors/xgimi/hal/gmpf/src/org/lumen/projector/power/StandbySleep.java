// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.Context;
import android.os.PowerManager;
import android.util.Log;
import android.view.KeyEvent;

import org.lumen.hdmi.SleepSource;
import org.lumen.menu.LampOff;
import org.lumen.projector.Family;
import org.lumen.projector.SafeHandler;
import org.lumen.projector.home.HomeSearch;

/**
 * How the gmpf families (Z9X, RS 20, HB) sleep: {@link StandbyController}, the light off at once and then STR; Android's
 * own sleep only when that standby cannot begin. During it the power key and OK wake, the mic key wakes and opens the
 * search of Lumen Home without voice (the first syllables would be lost), every other global key is swallowed: nothing
 * opens behind the black screen. Main thread.
 */
final class StandbySleep extends CurtainSleep {
    private static final String TAG = "LumenPower";

    /** PowerPolicy.install (process start). */
    static void install(Context app) {
        SafeHandler worker = SafeHandler.newThread("lumen-powerui");
        TimerLamp.install(app, worker);
        PowerUi.install(app, new StandbySleep());
        TimerFade.restoreAfterBoot(app, worker);
    }

    @Override public void sleep(Context app, String why) {
        boolean ok = false;
        try {
            ok = StandbyController.enter(app, why);
        } catch (Throwable t) {
            Log.e(TAG, "standby", t);
        }
        if (ok) return;
        try {
            SleepSource.goToSleep(app, PowerManager.GO_TO_SLEEP_REASON_POWER_BUTTON, 0);
        } catch (Throwable t) {
            Log.e(TAG, "goToSleep", t);
        }
        PowerActions.sleepSent(this::lighten);
    }

    @Override public LampOff lampOff(Context app) { return LampOffHal.get(app); }

    /** Orderly, so the next start does not take it for an unattended one (the boot-dark check). */
    @Override public void beforeHalt(boolean reboot, String why) {
        if (reboot) BootDark.orderly(why);
        else PowerMarks.offNow(why);
    }

    /** An update at work keeps the projector out of STR, and its end lets a standby go on into it ({@link StrGate}). */
    @Override public void updateState(Context app) { SleepEntry.onGateChanged(app, "updater"); }

    /** The boot after it stays dark ({@link BootDark}), so for the user it is a sleep. */
    @Override public boolean restartWhenOff(Context app, boolean ask) {
        UpdateRestart.ask(app, ask);
        return true;
    }

    /** The menu's Sleep would not sleep deep while a blocker holds: the family may say why. */
    @Override public String menuRefused(Context app) {
        String no = super.menuRefused(app);
        if (no == null) Family.powerMenuOpens(app);
        return no;
    }

    @Override protected boolean standbyKey(Context c, KeyEvent ev) {
        boolean down = ev.getAction() == KeyEvent.ACTION_DOWN;
        if (down) StandbyController.noteUserActivity();
        if (!StandbyState.isActive()) return false;
        if (!down || ev.getRepeatCount() != 0) return true;
        switch (ev.getKeyCode()) {
            case PowerKey.KEYCODE:
                StandbyController.exit("power key");
                return true;
            case KeyEvent.KEYCODE_SEARCH:
                StandbyController.exit("mic key");
                HomeSearch.open(c, false, "standby wake");
                return true;
            default:
                Log.i(TAG, "standby: global key " + ev.getKeyCode() + " ignored (power key or OK wakes)");
                return true;
        }
    }

    /**
     * Nothing is lifted during the standby. The vendor's auto keystone or autofocus, and its eye protection (whose restore
     * may light the lamp), are only looked at: the lamp is checked again.
     */
    @Override protected boolean standbyEvent(int type) {
        if (!StandbyState.isActive()) return false;
        if (type == 500 || type == 501 || type == 601 || type == 608) StandbyWatch.onVendorLampEvent(type);
        else if (PowerUi.needsLight(type)) StandbyWatch.onVendorMotionEvent(type);
        return true;
    }

    @Override protected boolean standbyAtShutdown(Context c) { return StandbyState.isActive(); }

    @Override protected void dim(Context app, int level, long ms) { TimerLamp.fadeDown(app, level, ms); }

    @Override protected void undim() { TimerLamp.restore(); }
}
