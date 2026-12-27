// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.util.Log;
import android.view.KeyEvent;

import org.lumen.projector.Marks;
import org.lumen.projector.hal.Clients;
import org.lumen.projector.hal.HalThread;
import org.lumen.projector.hal.PowerGmpf;
import org.lumen.projector.model.Unit;
import org.lumen.projector.panel.BootMark;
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
 * unmuted, the light back when it reads off. Both jobs run on the one HAL thread, in order.
 * <p>What a light standby owes is on the disk before it ({@link Marks}): a process that starts again during it ends it at the
 * next wake, and one that starts with the display on gives back what is left ({@link #onStart}). The mark goes when the vendor
 * has taken wakeUp(2) and the sound is back. A disk that refuses it changes the standby in one thing: the sound is not muted,
 * for nobody would unmute it after a crash, and the player is paused in its place. The light goes off either way.
 */
public final class VendorSleep {
    static final long HOLD_MS = 10_000L;
    /** The stock power off of a sleep holds the CPU this long at most (ShutdownThread takes its own lock). */
    static final long HALT_HOLD_MS = 60_000L;
    private static final String SUSPENDS = "/sys/power/suspend_stats/success";
    private static final String PREFS = "lumen_sleep";
    private static final String LIGHT = "light_standby";
    /** The boot of that standby: after the next one the vendor is awake by itself. */
    private static final String LIGHT_BOOT = "light_standby_boot";
    /** What a light standby owes: wakeUp(2) to the vendor, the sound to the user. */
    private static final int VENDOR = 1, SOUND = 2;
    /** What of it this process still has to give back. HAL thread. */
    private static int sOwed;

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
                String light = SleepSequences.sleep(g.power, temperatureErr, otaOnBoot, () -> stockPowerOff(c, "screen off"), () -> lightBegins(c, pm));
                if (light == null) {
                    if (sPoweringOff) return;
                    sSuspendsAtSleep = at;
                    Log.i(Unit.TAG, "sleep: vendor goToSleep(0, 0) sent (stock xgimiPrepareSleep)");
                    return;
                }
                sSuspendsAtSleep = null;
                Log.i(Unit.TAG, "sleep: light standby (stock needGotoSleep " + light + "), vendor goToSleep(4, 2) sent, no STR");
                quiet(c);
            } catch (Exception e) {
                letLight();                                         // no light standby: the suspend takes the light down
                throw e;
            } finally {
                w.release();
            }
        });
    }

    /** HAL thread, before goToSleep(4, 2): the CPU stays up, and what is owed is written down. */
    private static void lightBegins(Context c, PowerManager pm) {
        if (sLight == null) {
            sLight = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lumen:x50lightstandby");
            sLight.setReferenceCounted(false);
        }
        sLight.acquire();
        sOwed |= VENDOR;
        String boot = BootMark.bootId();
        if (Marks.keepSoon(prefs(c), e -> e.putBoolean(LIGHT, true).putString(LIGHT_BOOT, boot), LIGHT, LIGHT_BOOT)) sOwed |= SOUND;
    }

    /** The sound of a light standby: muted as the stock does, or without the mark only the player paused. */
    private static void quiet(Context c) {
        try {
            if ((sOwed & SOUND) != 0) {
                music(c, AudioManager.ADJUST_MUTE);
                return;
            }
            Log.w(Unit.TAG, "sleep: the mark is not on the disk, the player is paused and nothing is muted");
            AudioManager am = c.getSystemService(AudioManager.class);
            if (!am.isMusicActive()) return;
            long t = SystemClock.uptimeMillis();
            for (int action : new int[] {KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) am.dispatchMediaKeyEvent(new KeyEvent(t, t, action, KeyEvent.KEYCODE_MEDIA_PAUSE, 0));
        } catch (RuntimeException e) {
            Log.w(Unit.TAG, "sleep: the sound: " + e);
        }
    }

    /** HAL thread: what a process before this one still owes, as far as this one has not taken it over. True: something is owed. */
    private static boolean owes(Context c) {
        SharedPreferences p = prefs(c);
        if (sOwed == 0 && p.getBoolean(LIGHT, false)) {
            boolean thisBoot = !p.contains(LIGHT_BOOT) || BootMark.bootId().equals(p.getString(LIGHT_BOOT, ""));
            sOwed = thisBoot ? VENDOR | SOUND : SOUND;
        }
        return sOwed != 0;
    }

    /** HAL thread: {@code part} is given back. The mark goes with the last one. */
    private static void paid(Context c, int part) {
        if (sOwed == 0) return;
        sOwed &= ~part;
        if (sOwed == 0) Marks.paid(prefs(c), e -> e.remove(LIGHT).remove(LIGHT_BOOT));
    }

    private static void soundBack(Context c) {
        if ((sOwed & SOUND) == 0) return;
        try {
            music(c, AudioManager.ADJUST_UNMUTE);
            paid(c, SOUND);
        } catch (RuntimeException e) {
            Log.w(Unit.TAG, "wake: the sound is still muted, tried again at the next wake or start: " + e);
        }
    }

    private static void letLight() {
        try {
            if (sLight != null && sLight.isHeld()) sLight.release();
        } catch (RuntimeException e) {
            Log.w(Unit.TAG, "light standby wake lock: " + e);
        }
    }

    /** App start: a light standby that ended while no process of the app was there. One whose display is still off ends at its wake. */
    public static void onStart(Context c) {
        HalThread.post("light standby left", g -> {
            if (!ScreenState.now(c).isOn() || !owes(c)) return;
            Log.i(Unit.TAG, "start: a light standby of a process before this one is given back");
            back(c, g, true);
        });
    }

    public static void onScreenOn(Context c) {
        String now = suspends();
        HalThread.post("vendor wake", g -> {
            try {
                SleepRule.woke();                                   // behind this sleep's asks on this same thread
                sPrepared = false;
                String before = sSuspendsAtSleep;
                sSuspendsAtSleep = null;
                boolean light = owes(c);
                if (light || before != null && before.equals(now)) back(c, g, light);   // else an STR ran: the power HAL resumed the vendor
            } finally {
                letLight();                                         // whatever failed above: held on, the projector would never sleep again
            }
        });
    }

    /** HAL thread: the vendor awake and the light, again and again if it does not answer, and after a {@code light} standby the sound. */
    private static void back(Context c, Clients g, boolean light) {
        try {
            wake(c, g);
        } catch (Exception e) {
            Log.w(Unit.TAG, "wake: the vendor does not answer: " + e);
            int sleeps = sSleeps;
            HalThread.until("vendor wake", WAKE_MAX_MS, v -> { if (sleeps == sSleeps) wake(c, v); });
        } finally {
            if (light) soundBack(c);
        }
    }

    /** What the vendor needs at a wake that nothing resumed it for: the end of its light standby, and the light. HAL thread. */
    private static void wake(Context c, Clients g) throws Exception {
        boolean light = (sOwed & VENDOR) != 0;
        if (light) {
            g.power.lightWake();
            paid(c, VENDOR);
        }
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
    private static void light(Context c, PowerGmpf h) throws Exception {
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
