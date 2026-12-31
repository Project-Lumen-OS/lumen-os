// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;

import org.lumen.menu.PowerPress;
import org.lumen.menu.ResultKind;
import org.lumen.projector.R;
import org.lumen.projector.Ui;
import org.lumen.projector.host.PartsStart;
import org.lumen.projector.panel.BootPress;
import org.lumen.projector.panel.PowerKeyPrefs;
import org.lumen.projector.panel.PowerMenu;

/**
 * The remote's power key and the power menu of every projector. The key is KEYCODE_STB_POWER, a global key that
 * KeyReceiver gets, also while the projector is asleep: the image's key layouts give it to every power and sleep key of the
 * remotes and of the keypad, so none of them power-cycles the display. The system's own KEYCODE_POWER stays with the
 * factory remotes and does nothing on a short press while Android is awake.
 *
 * <p>What a press means is lumen-menu's {@link PowerPress} over the user's setting; what it does is {@link PowerActions}
 * and {@link PowerMenu}; what differs in a family is its {@link SleepPath}. The framework (PhoneWindowManager): asleep, the
 * DOWN only wakes; awake, the DOWN, its repeats (the first after 400 ms, then every 50 ms, with the same downTime) and the
 * UP arrive one by one and in order. Main thread.
 */
public final class PowerKey {
    private static final String TAG = "LumenPowerKey";
    static final int KEYCODE = KeyEvent.KEYCODE_STB_POWER;

    private static Context sApp;
    private static PowerPress sPress;
    private static PowerMenu sMenu;
    /** When the press of the event that is heard now went down (uptime). */
    private static long sDown;
    /** The next light check of the last wake, null when none is due. */
    private static Runnable sLightCheck;

    private PowerKey() { }

    private static PowerPress press(Context c) {
        if (sPress == null) {
            sApp = c.getApplicationContext();
            sPress = new PowerPress(PowerActions.path().lampOff(sApp), () -> PowerKeyPrefs.choice(sApp),
                    PowerKey::menuOpen, PowerKey::refuse);
        }
        return sPress;
    }

    /** The power menu is on the screen. */
    static boolean menuOpen() { return sMenu != null && sMenu.isShowing(); }

    /** One event of the key; {@code beganAsleep}: its press went down while the projector was asleep. */
    public static void on(Context ctx, KeyEvent ev, boolean beganAsleep) {
        PowerPress p = press(ctx);
        sDown = ev.getDownTime();
        if (p.isAsleep() && ScreenState.now(sApp).isOn()) wake();                  // its SCREEN_ON is still on the way
        switch (p.on(ev.getAction() == KeyEvent.ACTION_DOWN, ev.getRepeatCount(), ev.getDownTime(), ev.getEventTime(),
                ev.isCanceled(), beganAsleep)) {
            case MENU:
                if (SleepRule.noMoreSleep() == null) menu();
                else PowerActions.sleep("power key");               // the projector is about to turn itself off: the key does it now, as in the stock
                return;
            case SLEEP: if (!SleepTimer.finishNow("power key")) PowerActions.sleep("power key"); return;
            case MENU_SLEEP: sMenu.sleepNow("power key again"); return;
            case RELIGHT: Log.i(TAG, "the light back (turn off screen ends)"); return;
            default:
        }
    }

    /** Why the press that goes down now does nothing: the start of Android or of this app, the display off, an action that runs, a curtain (which it lifts). */
    private static String refuse() {
        String why = BootPress.refuse(sApp);
        // it may be heard seconds later, when the parts run: nobody waits for the menu of that press any more, and it counts to a power off
        if (why == null && PartsStart.during(sDown)) why = "the app was still starting";
        if (why == null && ScreenState.now(sApp).isOff()) why = "the display is off";
        if (why == null && PowerActions.isBusy()) why = "a power action runs";
        if (why == null) why = PowerActions.path().uncover();
        if (why != null) Log.i(TAG, "press ignored: " + why);
        return why;
    }

    private static void menu() {
        String no = PowerActions.path().menuRefused(sApp);
        if (no != null) Log.i(TAG, "no power menu: " + no);
        else powerMenu(sApp).show();
    }

    /** The sleep timer on its own, for somebody outside of the menu. */
    public static void showTimer(Context c) { powerMenu(c.getApplicationContext()).showTimer(); }

    private static PowerMenu powerMenu(Context app) {
        if (sMenu == null) sMenu = new PowerMenu(app, PowerActions.path().host(app), new Tiles(app));
        return sMenu;
    }

    /** SCREEN_OFF: every press belongs to the coming wake, the power action and the sleep timer are over. */
    public static void onScreenOff(Context c) {
        stopLightChecks();
        press(c).onSleep();
        PowerActions.finished();
        SleepTimer.onScreenOff();
    }

    /** SCREEN_ON, or the lamp-only standby ended. */
    public static void onScreenOn(Context c) {
        press(c);
        wake();
        PowerActions.finished();
    }

    /**
     * The presses of a wake do nothing until the light is back: as stock, one read a second from the first second on and at
     * most 7 s. Where a curtain covers the wake it refuses them itself.
     */
    private static void wake() {
        long now = SystemClock.uptimeMillis();
        sPress.onWake(now);
        stopLightChecks();
        if (PowerActions.path().curtain()) {
            sPress.lightCheck(now, true);
            return;
        }
        Runnable check = new Runnable() {
            @Override public void run() {
                PowerActions.path().readLight(sApp, on -> {
                    if (sLightCheck != this) return;                              // another sleep or wake came
                    long next = sPress.lightCheck(SystemClock.uptimeMillis(), on);
                    if (next > 0) {
                        Ui.main().postDelayed(this, next);
                        return;
                    }
                    sLightCheck = null;
                    Log.i(TAG, "the wake is over (light " + (on ? "on" : "not read on, last check") + ")");
                });
            }
        };
        sLightCheck = check;
        Ui.main().postDelayed(check, PowerPress.WAKE_CHECK_MS);
    }

    private static void stopLightChecks() {
        if (sLightCheck != null) Ui.main().removeCallbacks(sLightCheck);
        sLightCheck = null;
    }

    /** What the power menu's tiles do. */
    private static final class Tiles implements PowerMenu.Power {
        private final Context app;

        Tiles(Context app) { this.app = app; }

        @Override public String blocked() { return PowerActions.path().blocked(); }

        @Override public boolean covers() { return PowerActions.path().curtain(); }

        @Override public void screenOff() {
            PowerActions.path().lampOff(app).run(r -> {
                if (r.kind != ResultKind.DONE) PowerActions.path().host(app).toast(R.string.lumen_m_toast_failed);
            });
        }

        @Override public void sleep() { PowerActions.sleep("power menu"); }

        @Override public void powerOff() { PowerActions.powerOff("power menu"); }

        @Override public void restart() { PowerActions.restart("power menu"); }
    }
}
