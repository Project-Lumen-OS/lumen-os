// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.os.PowerManager;
import android.os.SystemProperties;
import android.util.Log;

import org.lumen.projector.hal.Clients;
import org.lumen.projector.hal.HalThread;
import org.lumen.projector.model.Unit;
import org.lumen.projector.panel.Halt;

import java.io.BufferedReader;
import java.io.FileReader;

/**
 * The vendor half of every Android sleep of the MT9681 family (SCREEN_OFF, whatever put Android to sleep: the power
 * key, the timer, CEC, the idle timeout), in the stock mode the vendor flags choose ({@link SleepSequences#sleep}).
 * <p>STR (the normal case): as stock xgimiPrepareSleep inside goToSleep. A sleep Lumen starts (the power key path,
 * Mt9681SleepPath, and every org.lumen.hdmi.SleepSource sleep) sends it BEFORE the system power key / goToSleep
 * ({@link #beforeSleep}), so it comes before the framework's ARC termination and {@code <Standby>} as on stock; a sleep
 * Lumen did not start (an incoming CEC {@code <Standby>}, adb) sends it at SCREEN_OFF. A partial wake lock (at most
 * {@link #HOLD_MS}) keeps the kernel from suspending before the vendor answered, so the prepare always comes before
 * the power HAL's own goToSleep(2, 1) at the suspend entry. When Android wakes without an STR in between
 * (suspend_stats success unchanged: a press inside the seconds before the suspend), nothing resumed the vendor, so the
 * light is given back the stock way (LightSequences.on: read first, nothing when it reads on).
 * <p>Sleep or power off (the core's power.SleepRule, stock getShutdownMode inside goToSleep(100)): an STR sleep asks it
 * once, before its prepare (in {@link #beforeSleep} or at SCREEN_OFF); where stock powers off (setup not complete, the
 * 15th sleep of a boot) the shared Halt powers the projector off and no prepare goes out. The light standby never asks
 * (stock needGotoSleep leaves goToSleep(100) out).
 * <p>Light standby (PJLink on, the serial control on with console type 2, or boot mode above 0): as stock
 * XgimiWindowManagerDomestic SleepThread, music muted and gotoSleep(4, 2); a wake lock is held until the wake, so the
 * kernel never suspends and the vendor's PJLink and serial control keep answering. At the wake: wakeUp(2), music
 * unmuted, the light back when it reads off. The state sits in device-protected prefs, so a restart of this process
 * during the standby still ends it at the next wake. Both jobs run on the one HAL thread, in order.
 */
public final class VendorSleep {
    static final long HOLD_MS = 10_000L;
    /** The stock power off of a sleep holds the CPU this long at most (ShutdownThread takes its own lock). */
    static final long HALT_HOLD_MS = 60_000L;
    private static final String SUSPENDS = "/sys/power/suspend_stats/success";
    private static final String PREFS = "lumen_sleep";
    private static final String LIGHT = "light_standby";

    /** suspend_stats success at the last STR prepare, null when no prepare waits for its wake. HAL thread. */
    private static String sSuspendsAtSleep;
    /** Held for the whole light standby (no STR), released at the wake. HAL thread. */
    private static PowerManager.WakeLock sLight;
    /** A vendor that does not answer at a wake is asked again for this long, or until the next sleep. */
    private static final long WAKE_MAX_MS = 60_000L;
    /** The sleeps so far. HAL thread. */
    private static int sSleeps;
    /** The STR prepare of this sleep went out before the sleep ({@link #beforeSleep}). HAL thread. */
    private static boolean sPrepared;
    /** This sleep became the stock power off ({@link #stockPowerOff}). */
    private static volatile boolean sPoweringOff;
    /** {@link #beforeSleep} waits at most this long for the vendor (stock: a synchronous call in goToSleep). */
    static final long BEFORE_WAIT_MS = 2_000L;

    private VendorSleep() {}

    /**
     * Before a Lumen sleep (org.lumen.hdmi.SleepSource.beforeSleep, never on the HAL thread): the stock STR prepare now
     * when this sleep is an STR one (the light standby stays at SCREEN_OFF, as SleepSequences decides there). Waits for
     * the vendor, at most {@link #BEFORE_WAIT_MS}.
     */
    public static void beforeSleep(Context c) {
        boolean temperatureErr = SystemProperties.getBoolean("sys.xgimi.xrm.temperature_err", false);
        boolean otaOnBoot = SystemProperties.getInt("xgimi.ota.update.onboot", 0) == 2;
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        HalThread.post("vendor sleep before the sleep", g -> {
            sSleeps++;
            try {
                if (sPrepared || SleepSequences.lightStandby(g.power, temperatureErr, otaOnBoot) != null) return;
                if (stockPowerOff(c, "before the sleep")) return;   // getShutdownMode comes before the prepare
                SleepSequences.prepare(g.power);
                sPrepared = true;
                Log.i(Unit.TAG, "sleep: vendor goToSleep(0, 0) sent before the sleep (stock xgimiPrepareSleep in goToSleep)");
            } finally {
                done.countDown();
            }
        });
        try {
            if (!done.await(BEFORE_WAIT_MS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                Log.w(Unit.TAG, "sleep: the vendor did not answer in " + BEFORE_WAIT_MS + " ms, the sleep goes on");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public static void onScreenOff(Context c) {
        PowerManager pm = c.getSystemService(PowerManager.class);
        PowerManager.WakeLock w = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lumen:x50sleep");
        w.setReferenceCounted(false);
        w.acquire(HOLD_MS);
        String at = suspends();
        boolean temperatureErr = SystemProperties.getBoolean("sys.xgimi.xrm.temperature_err", false);
        boolean otaOnBoot = SystemProperties.getInt("xgimi.ota.update.onboot", 0) == 2;
        HalThread.post("vendor sleep", g -> {
            sSleeps++;
            try {
                if (sPrepared) {
                    sPrepared = false;
                    sSuspendsAtSleep = at;
                    Log.i(Unit.TAG, "sleep: the vendor prepare went out before the sleep, nothing more at SCREEN_OFF");
                    return;
                }
                String light = SleepSequences.sleep(g.power, temperatureErr, otaOnBoot, () -> stockPowerOff(c, "screen off"));
                if (light == null) {
                    if (sPoweringOff) return;
                    sSuspendsAtSleep = at;
                    Log.i(Unit.TAG, "sleep: vendor goToSleep(0, 0) sent (stock xgimiPrepareSleep)");
                    return;
                }
                sSuspendsAtSleep = null;
                prefs(c).edit().putBoolean(LIGHT, true).commit();
                if (sLight == null) {
                    sLight = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lumen:x50lightstandby");
                    sLight.setReferenceCounted(false);
                }
                sLight.acquire();
                music(c, AudioManager.ADJUST_MUTE);
                Log.i(Unit.TAG, "sleep: light standby (stock needGotoSleep " + light + "), vendor goToSleep(4, 2) sent, no STR");
            } finally {
                w.release();
            }
        });
    }

    public static void onScreenOn(Context c) {
        String now = suspends();
        HalThread.post("vendor wake", g -> {
            SleepRule.woke();                                   // behind this sleep's asks on this same thread
            sPrepared = false;
            String before = sSuspendsAtSleep;
            sSuspendsAtSleep = null;
            boolean light = prefs(c).getBoolean(LIGHT, false);
            if (!light && (before == null || !before.equals(now))) return;   // an STR ran: the power HAL resumed the vendor
            if (light) prefs(c).edit().putBoolean(LIGHT, false).commit();
            try {
                wake(c, g, light);
            } catch (Exception e) {
                Log.w(Unit.TAG, "wake: the vendor does not answer: " + e);
                int sleeps = sSleeps;
                HalThread.until("vendor wake", WAKE_MAX_MS, v -> { if (sleeps == sSleeps) wake(c, v, light); });
            } finally {
                if (light) music(c, AudioManager.ADJUST_UNMUTE);
                if (light && sLight != null) sLight.release();
            }
        });
    }

    /** What the vendor needs at a wake that nothing resumed it for: the end of its light standby, and the light. HAL thread. */
    private static void wake(Context c, Clients g, boolean light) throws Exception {
        if (light) g.power.lightWake();
        light(c, g.power);
        Log.i(Unit.TAG, light ? "wake: light standby ended, vendor wakeUp(2) sent (stock SleepThread)"
                : "wake without STR: the light back (the vendor was not resumed)");
    }

    /** The stop of the stock before a power off or a restart ({@link VendorHalt.Vendor}), behind what the HAL thread still does. */
    public static void halt(boolean restart, VendorHalt.Answer answer) {
        HalThread.post("vendor stop", g -> {
            String fault = null;
            try {
                SleepSequences.halt(g.power, restart);
            } catch (Exception e) {
                fault = e.toString();
            }
            answer.done(fault);
        });
    }

    /** The light back, on the HAL thread: not when the projector sleeps again meanwhile, the next wake brings it. */
    private static void light(Context c, LightHal h) throws Exception {
        if (ScreenState.now(c).isOn()) LightSequences.on(h);
        else Log.i(Unit.TAG, "wake over before its light: the display is not on any more");
    }

    /** Stock SleepThread: adjustStreamVolume(STREAM_MUSIC, ADJUST_MUTE / ADJUST_UNMUTE, 0). */
    private static void music(Context c, int how) {
        c.getSystemService(AudioManager.class).adjustStreamVolume(AudioManager.STREAM_MUSIC, how, 0);
    }

    /** The stock power off of a sleep has started (Mt9681SleepPath then sends no power key). */
    static boolean poweringOff() {
        return sPoweringOff;
    }

    /**
     * The stock choice of an STR sleep (the core's one rule, power.SleepRule: stock asks getShutdownMode inside
     * goToSleep(100), after needGotoSleep chose no light standby). True when this sleep is a power off, which is then
     * under way: the shared Halt (Android's shutdown) on its own thread, the CPU held until ShutdownThread has it, no
     * prepare sent. HAL thread.
     */
    private static boolean stockPowerOff(Context c, String where) {
        String off = SleepRule.decide(c);
        if (off == null) return false;
        if (sPoweringOff) return true;
        sPoweringOff = true;
        final String why = "sleep (" + where + "): " + off + ", stock powers off instead of STR";
        Log.i(Unit.TAG, why);
        PowerManager.WakeLock w = c.getSystemService(PowerManager.class)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lumen:x50halt");
        w.setReferenceCounted(false);
        w.acquire(HALT_HOLD_MS);
        new Thread(() -> {
            try {
                Halt.powerOff(c, why);
            } catch (Throwable t) {
                sPoweringOff = false;
                w.release();
                Log.e(Unit.TAG, "stock power off failed: " + t);
            }
        }, "lumen-halt").start();
        return true;
    }

    private static SharedPreferences prefs(Context c) {
        return c.createDeviceProtectedStorageContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static String suspends() {
        try (BufferedReader r = new BufferedReader(new FileReader(SUSPENDS))) {
            String s = r.readLine();
            return s == null ? "" : s.trim();
        } catch (Exception e) {
            return "";
        }
    }
}
