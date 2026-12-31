// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.app.DreamManager;
import android.content.Context;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;

import org.lumen.projector.Hal;
import org.lumen.projector.Ui;
import org.lumen.projector.battery.Battery;
import org.lumen.projector.cec.CecPolicy;
import org.lumen.projector.dream.Screensaver;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.projector.ui.Panel;
import org.lumen.projector.ui.Stay;

/**
 * The lamp-only standby of the Play 6: the stock power menu's "Screen off" (关屏), the default
 * short press of the remote power key while STR is not proven on the unit (Play6Sleep; the vendor's STR has come back as a cold boot).
 * Android stays awake and only the lamp goes off (IGmpf 195 through power/Lamp), so any remote key
 * brings the picture back in well under a second. It has no STR gate (Play6Sleep decides STR first), no lamp watchdog and
 * does not enter again after a start of the app; {@link StandbyState}, {@link QuietSession} and what the HDMI devices hear
 * ({@link CecPolicy}) are those of every standby.
 *
 * {@link #enter} (main thread; the wake curtain is already black after the short-press fade): every overlay
 * closed, a running sleep-timer fade ended, a running dream stopped, the screen wake lock "p6:standby"
 * (SCREEN_BRIGHT | ON_AFTER_RELEASE, so neither the screen timeout nor the screensaver starts), every player paused and
 * the sound muted, the curtain black, a full-screen focusable key catcher (keys go to us, not to the app below), the lamp
 * off (Lamp.off: 196, 195(false), 196), the deadline armed, STANDBY_CHANGED sent.
 * {@link #exit} (the first key DOWN of any remote key, a HOME press, another window taking the focus):
 * the catcher closed, the lamp on (Lamp.on: 195(true), 196 polled), then the curtain's quick reveal,
 * the sound back, the sleep timer's faded volume back, the wake lock released.
 * Deadline: after {@value #ADAPTER_MAX_MIN} min on the adapter (persist.lumen.p6.standby_max_min) and
 * {@value #BATTERY_MAX_MIN} min on battery (or the adapter value when that is smaller), measured from
 * enter and re-armed when the battery state changes, the projector really powers off through the power
 * menu's own Power off (PowerActions.powerOff). The lamp is not relit.
 * A SCREEN_OFF or ACTION_SHUTDOWN while active ends the state without touching the lamp, and once a power off or a restart is
 * on its way no key lights it any more.
 *
 * The HDMI source is never switched by the standby: the TIF session stays while Android is awake, and
 * lumen-hdmi InputWindow holds a switch to HDMI that comes during the standby until {@link #exit}.
 * Log tag LumenStandby. Main thread only.
 */
public final class LampStandby {
    private static final String TAG = "LumenStandby";
    /** Deadline on the adapter, minutes; persist.lumen.p6.standby_max_min overrides it (tests). */
    static final int ADAPTER_MAX_MIN = 120;
    /** Deadline on battery (or unknown power source), minutes; never longer than the adapter value. */
    static final int BATTERY_MAX_MIN = 15;
    static final String PROP_MAX_MIN = "persist.lumen.p6.standby_max_min";

    private static Context sApp;
    private static long sEnteredAt;
    private static String sEnterWhy;
    private static PowerManager.WakeLock sWakeLock;
    private static KeyCatcher sCatcher;
    /** exit / deadline / screen off is closing the catcher itself: its dismissal is not a user exit. */
    private static boolean sClosing;
    /** The key whose first DOWN ended the standby: its repeats and UP are swallowed too. */
    private static long sSwallowDownTime = -1;
    private static final Runnable sDeadline = LampStandby::onDeadline;

    private LampStandby() {}

    /** Play6Sleep.install (main thread, once): re-arm the deadline when the battery state changes. */
    static void install(Context app) {
        if (sApp != null) return;
        sApp = app.getApplicationContext();
        Battery.addListener(() -> { if (StandbyState.isActive()) armDeadline(); });
    }

    /** The start gate (the user unlocked): the sound that a standby of a process before this one left muted. */
    static void onGateOpen(Context app) {
        QuietSession.install(app);
        if (!StandbyState.isActive()) QuietSession.unmute("app start, not in standby");
    }

    /** One line for Projector settings > Diagnostics. Main thread. */
    public static String describe() {
        if (!StandbyState.isActive()) {
            String b = Play6Sleep.strBlocker(sApp);
            return "off; a short press now gives " + (b == null ? "lamp off + STR" : "the lamp-only standby (STR: " + b + ")");
        }
        long min = (SystemClock.elapsedRealtime() - sEnteredAt) / 60_000;
        return "on for " + min + " min (" + sEnterWhy + "), power off after " + limitMin() + " min";
    }

    // ================================================================== enter / exit
    /** Play6Sleep.sleep: the lamp-only standby. The curtain is black already. Main thread. */
    static void enter(Context ctx, String why) {
        final Context app = ctx.getApplicationContext();
        if (sApp == null) sApp = app;
        if (StandbyState.isActive()) return;
        LampOffHal.get(app).onSleep();                      // the standby owns the light now (its exit lights it)
        StandbyState.to(StandbyState.Phase.HELD);
        try { org.lumen.projector.eye.EyeGuard.onStandbyChanged(true); } catch (Throwable t) { Log.w(TAG, "eye: " + t); }
        sClosing = false;
        sEnteredAt = SystemClock.elapsedRealtime();
        sEnterWhy = why;
        Log.i(TAG, "enter (" + why + ")");
        try { OverlayHost.get(app).dismissAll(false); } catch (Throwable t) { Log.w(TAG, "overlays: " + t); }
        try { SleepTimer.onScreenOff(); } catch (Throwable t) { Log.w(TAG, "timer: " + t); }  // a timer fade ends here
        try { Hal.stopMotor(); } catch (Throwable t) { Log.w(TAG, "motor: " + t); }
        try {
            DreamManager dm = app.getSystemService(DreamManager.class);
            if (dm != null && dm.isDreaming()) dm.stopDream();
        } catch (Throwable t) {
            Log.w(TAG, "stopDream: " + t);
        }
        holdScreen(app);
        QuietSession.install(app);
        QuietSession.begin();
        try { WakeCurtain.onScreenOff(app); } catch (Throwable t) { Log.w(TAG, "curtain: " + t); }   // black now
        Screensaver.end("standby");                                 // the level of the user back under the black, before the lamp goes off
        showCatcher(app);
        Lamp.off("standby", on -> {
            if (!StandbyState.isActive()) return;
            if (!Boolean.FALSE.equals(on)) Log.w(TAG, "lamp off not confirmed (196 " + on + "): staying in standby");
        });
        CecPolicy.onLampOnlyStandby(app, why);                       // Android stays awake and tells the HDMI devices nothing
        armDeadline();
        StandbyState.tell(app);
    }

    /** An HDMI device turned the projector on over CEC (cec.CecPolicy, as the stock). Main thread. */
    public static void exitForCec(Context ctx, String why) {
        exit(ctx, why);
    }

    /** The user is back (a key, HOME, another window): lamp on, picture, sound. Main thread. */
    static void exit(Context ctx, String why) {
        if (!StandbyState.isActive()) return;
        if (StandbyState.shutdownInFlight()) {
            Log.i(TAG, "exit (" + why + ") ignored: a power off is on its way, and the lamp would come on for it");
            return;
        }
        final Context app = ctx.getApplicationContext();
        Log.i(TAG, "exit (" + why + ") after " + (SystemClock.elapsedRealtime() - sEnteredAt) / 1000 + " s");
        StandbyState.woken();
        end();
        try { WakeCurtain.onStandbyWake(); } catch (Throwable t) { Log.w(TAG, "curtain: " + t); }
        Lamp.on("standby exit", on -> {
            try { org.lumen.projector.eye.EyeGuard.onLampOn(); } catch (Throwable t) { Log.w(TAG, "eye: " + t); }
            WakeCurtain.onLampOn();                                  // reveal also if 196 stayed unknown
            if (!Boolean.TRUE.equals(on)) Log.w(TAG, "lamp on not confirmed (196 " + on + ")");
        });
        try { TimerFade.restoreVolume(app); } catch (Throwable t) { Log.w(TAG, "volume: " + t); }
        CecPolicy.onStandbyExit(app, why);                              // the soundbar
        org.lumen.hdmi.InputWindow.get().onStandbyEnd();                // a switch to HDMI that waited
        StandbyState.tell(app);
    }

    /** SCREEN_OFF while active (an Android sleep took over): the state ends, the lamp is left alone. */
    static void onScreenOff(Context ctx) {
        if (!StandbyState.isActive()) return;
        Log.i(TAG, "screen off during standby: standby ends (the lamp stays as it is)");
        Context app = ctx.getApplicationContext();
        end();
        StandbyState.tell(app);
    }

    /** ACTION_SHUTDOWN while active (our deadline or any other power-off): end the state quietly. */
    static void onShutdown(Context ctx) {
        if (!StandbyState.isActive()) return;
        Log.i(TAG, "shutdown during standby");
        end();
    }

    /** Releases what enter took (wake lock, audio, catcher, deadline). The lamp is the caller's. */
    private static void end() {
        StandbyState.to(StandbyState.Phase.NONE);
        try {
            Ui.main().removeCallbacks(sDeadline);
            closeCatcher();
            QuietSession.end("standby exit");
        } finally {
            releaseScreen();
        }
    }

    // ================================================================== deadline
    /** The deadline for the power source right now, in minutes. */
    private static int limitMin() {
        int p = SystemProperties.getInt(PROP_MAX_MIN, ADAPTER_MAX_MIN);
        int adapter = p >= 1 ? p : ADAPTER_MAX_MIN;
        Battery.State s = Battery.current();
        boolean onAdapter = s != null && Boolean.TRUE.equals(s.adapter);
        return onAdapter ? adapter : Math.min(BATTERY_MAX_MIN, adapter);
    }

    /** (Re)arms the deadline from the moment of enter; a deadline already past powers off now. */
    private static void armDeadline() {
        Ui.main().removeCallbacks(sDeadline);
        long left = sEnteredAt + limitMin() * 60_000L - SystemClock.elapsedRealtime();
        Ui.main().postDelayed(sDeadline, Math.max(0, left));
    }

    /** The standby lasted its limit: the real power off (the power menu's Power off). */
    private static void onDeadline() {
        if (!StandbyState.isActive() || sApp == null) return;
        final Context app = sApp;
        Log.i(TAG, "deadline: " + limitMin() + " min in standby, powering off");
        end();
        StandbyState.tell(app);
        PowerActions.powerOff("standby deadline");
    }

    // ================================================================== screen
    private static void holdScreen(Context app) {
        try {
            PowerManager pm = app.getSystemService(PowerManager.class);
            if (pm == null) return;
            @SuppressWarnings("deprecation")
            PowerManager.WakeLock wl = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK
                    | PowerManager.ON_AFTER_RELEASE, "p6:standby");
            wl.setReferenceCounted(false);
            wl.acquire((ADAPTER_MAX_MIN + 10) * 60_000L);         // the deadline ends it long before
            sWakeLock = wl;
        } catch (Throwable t) {
            Log.w(TAG, "wake lock: " + t);
        }
    }

    private static void releaseScreen() {
        PowerManager.WakeLock wl = sWakeLock;
        sWakeLock = null;
        try { if (wl != null && wl.isHeld()) wl.release(); } catch (Throwable t) { Log.w(TAG, "release: " + t); }
    }

    // ================================================================== keys
    /**
     * Play6Sleep.standbyKey, every global key (the power key too): while active, the first DOWN of any key
     * ends the standby and is consumed, and so are the repeats and the UP of that same press. True when
     * consumed. Main thread.
     */
    static boolean onGlobalKey(Context ctx, KeyEvent ev) {
        CecPolicy.onUserKey();
        if (sSwallowDownTime >= 0 && ev.getDownTime() == sSwallowDownTime) {
            if (ev.getAction() == KeyEvent.ACTION_UP) sSwallowDownTime = -1;
            return true;
        }
        if (!StandbyState.isActive()) return false;
        if (ev.getAction() == KeyEvent.ACTION_DOWN) {
            sSwallowDownTime = ev.getDownTime();
            exit(ctx, "key " + ev.getKeyCode());
        }
        return true;
    }

    private static void showCatcher(Context app) {
        try {
            KeyCatcher c = new KeyCatcher();
            sCatcher = c;
            if (!OverlayHost.get(app).show(c)) {
                sCatcher = null;
                Log.w(TAG, "key catcher could not be shown: only global keys end the standby");
            }
        } catch (Throwable t) {
            Log.w(TAG, "key catcher: " + t);
        }
    }

    private static void closeCatcher() {
        KeyCatcher c = sCatcher;
        sCatcher = null;
        if (c == null) return;
        sClosing = true;
        try { if (c.isShowing()) c.dismiss(); } catch (Throwable t) { Log.w(TAG, "catcher: " + t); }
        sClosing = false;
    }

    /** The catcher went away without us (HOME closes panels, another window took the focus): the user is back. */
    private static void onCatcherGone(KeyCatcher c) {
        if (c != sCatcher || sClosing || !StandbyState.isActive() || sApp == null) return;
        sCatcher = null;
        exit(sApp, "home key or another window");
    }

    /**
     * A full-screen, empty, focusable overlay under the black curtain while the lamp is off: D-pad, OK,
     * BACK and the other non-global keys reach this window instead of the app below; the first DOWN ends
     * the standby, every key is consumed. Never hides by itself.
     */
    private static final class KeyCatcher extends Panel {
        @Override protected View onCreateView(Context ctx) {
            View v = new View(ctx);
            v.setFocusable(true);
            v.setDefaultFocusHighlightEnabled(false);
            return v;
        }

        @Override protected WindowManager.LayoutParams onCreateLayoutParams(Context ctx) {
            WindowManager.LayoutParams lp = OverlayHost.fullscreenParams();
            lp.setTitle("P6StandbyKeys");
            return lp;
        }

        @Override protected Stay stay() { return Stay.OPEN; }

        @Override protected void onShown(View root) { }

        @Override protected void animateOut(View root, Runnable end) { end.run(); }

        @Override protected boolean onKeyEvent(KeyEvent ev) {
            if (ev.getAction() == KeyEvent.ACTION_DOWN && ev.getRepeatCount() == 0 && StandbyState.isActive() && sApp != null) {
                exit(sApp, "key " + ev.getKeyCode() + " (catcher)");
            }
            return true;
        }

        @Override protected void onDismissed() {
            onCatcherGone(this);
        }
    }
}
