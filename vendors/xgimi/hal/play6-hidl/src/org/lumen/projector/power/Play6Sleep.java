// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.PowerManager;
import android.os.SystemProperties;
import android.util.Log;
import android.view.KeyEvent;

import org.lumen.hdmi.SleepSource;
import org.lumen.menu.LampOff;
import org.lumen.projector.AiScenePolicy;
import org.lumen.projector.Hal;
import org.lumen.projector.R;
import org.lumen.projector.Ui;
import org.lumen.projector.cec.CecPolicy;
import org.lumen.projector.dream.Screensaver;
import org.lumen.projector.eye.EyeGuard;
import org.lumen.projector.ui.OverlayHost;

/**
 * How the Play 6 sleeps: the lamp-only standby ({@link LampStandby}: the light off by IGmpf 195, Android awake, any key of
 * the remote back in under a second, a real power off after its deadline), the stock "Screen off". STR (the light off by
 * 195 first, then Android's sleep without a doze, as stock) only with the property {@value #PROP_STR} at 1: on a test unit it
 * came back as a cold boot after some sleeps. No vendor property, and IGmpf 241 only before a power off or a restart ({@link GmpfHalt}).
 *
 * <p>After a wake the light does not simply follow the display: 196 is read until it is on, 195(true) is sent only when the
 * vendor did not relight it, then the curtain opens. Main thread.
 */
public final class Play6Sleep extends CurtainSleep {
    private static final String TAG = "LumenPower";
    static final String PROP_STR = "persist.lumen.p6.str";
    /** STR: the light-off may take this long before Android sleeps anyway. */
    private static final long STR_LAMP_WAIT_MS = 1_500;
    /** A power off or restart that has not happened after this long counts as failed. */
    private static final long HALT_STUCK_MS = 60_000;
    /** A stock power off keeps the CPU up this long at most (ShutdownThread takes its own lock). */
    private static final long HALT_HOLD_MS = 60_000;
    private static final String USB_STATE = "android.hardware.usb.action.USB_STATE";

    private static boolean sInstalled;

    /** Process start (Play6Modules), once: no HAL call. The display is told to {@link #onScreenOff} and {@link #onScreenOn} from then on. */
    public static void install(Context ctx) {
        if (sInstalled) return;
        sInstalled = true;
        Context app = ctx.getApplicationContext();
        PowerUi.install(app, new Play6Sleep());
        LampStandby.install(app);
        LampOffHal.get(app);                                            // a light off of this boot stays ours, an older mark relights
    }

    /**
     * The start gate (boot complete, the user unlocked): the volume that a timer's fade left before a power off, and the sound
     * that a standby of a process before this one left muted.
     */
    public static void onGateOpen(Context app) {
        if (ScreenState.now(app).isOn()) TimerFade.restoreVolume(app);
        Ui.main().post(() -> LampStandby.onGateOpen(app));
    }

    public static void onScreenOff(Context app) {
        part("lamp off", () -> LampOffHal.get(app).onSleep());
        part("standby", () -> LampStandby.onScreenOff(app));
        part("motor", Hal::stopMotor);
        part("overlays", () -> OverlayHost.get(app).onScreenOff());
        PowerUi.onScreenOff();
        part("cec", CecPolicy::onScreenOff);
        part("stock rule", () -> stockPowerOff(app));
    }

    public static void onScreenOn() {
        SleepRule.woke();
        part("cec", CecPolicy::onScreenOn);
        part("ai picture", () -> AiScenePolicy.reassert("screen on"));
        PowerUi.onScreenOn();
        part("lamp", () -> Lamp.awaitOn("screen on", on -> {
            // stays black while the light is definitely off: the curtain has its own limit
            if (!Boolean.FALSE.equals(on)) WakeCurtain.onLampOn();
            part("eye protection", EyeGuard::onLampOn);
            part("screensaver light", () -> Screensaver.end("lamp on"));   // what a sleep of Android's left lowered
        }));
    }

    /** A sleep that Lumen did not start asks the stock rule too; our own asked already and gets the same answer. */
    private static void stockPowerOff(Context app) {
        String off = SleepRule.decide(app);
        if (off == null) return;
        Log.i(TAG, "power off instead of STR (screen off): " + off + ", as stock");
        part("wake lock", () -> app.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lumen:p6halt")
                .acquire(HALT_HOLD_MS));
        PowerActions.powerOff("sleep: " + off);
    }

    @Override public void sleep(Context app, String why) {
        if (!Hal.isGateOpen()) {                                        // before it nothing may reach the HAL
            Log.i(TAG, "sleep (" + why + ") refused: start gate closed");
            PowerActions.finished();
            lighten();
            Ui.toast(app, R.string.toast_not_ready);
            return;
        }
        String blocker = strBlocker(app);
        if (blocker != null) {
            Log.i(TAG, "lamp-only standby (" + why + "; STR: " + blocker + ")");
            PowerActions.finished();                                    // no SCREEN_OFF will come
            LampStandby.enter(app, why);
            return;
        }
        String off = SleepRule.decide(app);                             // the stock choice, before the light goes off
        if (off != null) {
            Log.i(TAG, "power off instead of STR (" + why + "): " + off + ", as stock");
            PowerActions.finished();
            PowerActions.powerOff("sleep: " + off);
            return;
        }
        Log.i(TAG, "STR (" + why + "): light off, then the Android sleep");
        final boolean[] sent = {false};
        Runnable go = () -> {
            if (sent[0]) return;
            sent[0] = true;
            goToSleep(app);
        };
        Screensaver.end("STR");                                         // no level is sent with the lamp off
        Lamp.off("before STR", on -> go.run());
        Ui.main().postDelayed(go, STR_LAMP_WAIT_MS);
    }

    private void goToSleep(Context app) {
        try {
            SleepSource.goToSleep(app, PowerManager.GO_TO_SLEEP_REASON_POWER_BUTTON, PowerManager.GO_TO_SLEEP_FLAG_NO_DOZE);
        } catch (Throwable t) {
            Log.e(TAG, "goToSleep", t);
        }
        PowerActions.sleepSent(() -> {
            SleepRule.woke();                                           // no sleep happened
            Lamp.on("sleep refused", null);
            lighten();
        });
    }

    /**
     * Why the projector may not go to STR now, null when it may: the switch is off, a USB host is on the cable (it reset the
     * chip of the Z9X after the suspend) or an update is being installed. Any thread.
     */
    static String strBlocker(Context app) {
        if (SystemProperties.getInt(PROP_STR, 0) != 1) return PROP_STR + " is not 1";
        if (app == null) return "not started";
        try {
            Intent i = app.registerReceiver(null, new IntentFilter(USB_STATE), Context.RECEIVER_EXPORTED);
            if (i != null && i.getBooleanExtra("connected", false)) return "USB host connected";
        } catch (Throwable t) {
            return "USB state unknown (" + t.getClass().getSimpleName() + ")";
        }
        return "running".equals(SystemProperties.get("init.svc.update_engine", "")) ? "update installing" : null;
    }

    @Override public LampOff lampOff(Context app) { return LampOffHal.get(app); }

    /** The ambient light without a colour and the speaker mode put the lamp out too. */
    @Override public boolean dark(Context app) { return super.dark(app) || LampLoan.anyOut(); }

    @Override public void beforeHalt(boolean reboot, String why) { StandbyState.shutdownAsked(HALT_STUCK_MS); }

    @Override public void haltFailed() { StandbyState.shutdownFailed(); }

    /** Any key ends the standby and does no more. */
    @Override protected boolean standbyKey(Context c, KeyEvent ev) { return LampStandby.onGlobalKey(c, ev); }

    @Override protected boolean standbyAtShutdown(Context c) {
        boolean was = StandbyState.isActive();
        LampStandby.onShutdown(c);
        return was;
    }

    private static void part(String what, Runnable r) {
        try {
            r.run();
        } catch (Throwable t) {
            Log.w(TAG, what + ": " + t);
        }
    }
}
