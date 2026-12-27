// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.util.Log;

import org.lumen.projector.Hal;

import java.util.function.Consumer;

/**
 * Whether a boot must stay dark. A reset that nobody asked for while the projector was dark and ours would leave it on in an
 * empty room: it is powered off again. {@link #unattended} is the exact rule: the boot before ended in the state 'standby' or
 * 'sleep' (also the STR state) without an orderly shutdown mark or init reason, boot_reason 0xF1 or 0xD1, wake source
 * "(null)", wdt_reset_chk pm51-wdt-reset, a valid RTC; or it ended in the state 'off' and a 0xF1 reset came less than
 * {@value #OFF_RESET_WINDOW_MS} ms after our power-off. An AC plug-in (0xF1 + keypad0 + no-pm-wdt-reset) is left alone. At most
 * {@value #MAX_CONSECUTIVE} in a row; never while the running slot is an unconfirmed update (the health gate must run;
 * "reboot,lumen-ota*" reasons are orderly anyway); kill switch persist.lumen.bootdark=0.
 *
 * <p>An update that restarted the projector in place of a sleep asks for a dark boot too ({@link #nextBootDark}).
 * {@link PowerMarks} keep how a boot ended, for the next one. The check runs on the thread of the marks.
 */
public final class BootDark {
    private static final String TAG = "LumenStandby";

    private static final String K_CHECKED_THIS = "bootdark_boot";
    /** Consecutive boot-dark power-offs (reset by any boot that is not an unattended reset). */
    private static final String K_COUNT = "bootdark_count";
    /** Boot id whose check reached its verdict (once per boot, across starts of the app). */
    private static final String K_CHECKED = "bootdark_checked_boot";
    /** Boot id of the boot that saw Intent.ACTION_SHUTDOWN (orderly framework reboot / power-off). */
    private static final String K_ORDERLY_BOOT = "pw_orderly_boot", K_ORDERLY_WHY = "pw_orderly_why";
    /** How the boot before ended, as this boot saw it at its first start of the app (K_PREV_FOR = this boot id). */
    private static final String K_PREV_FOR = "pw_prev_for_boot", K_PREV_STATE = "pw_prev_state", K_PREV_OFF_WALL = "pw_prev_off_wall",
            K_PREV_ORDERLY = "pw_prev_orderly";
    /** The next boot goes dark at once. */
    private static final String K_DARK_NEXT = "pw_dark_next_boot";

    private static final String PROP_SWITCH = "persist.lumen.bootdark";
    private static final String PROP_BOOT_REASON = "sys.lumen.boot_reason";
    private static final String PROP_WAKE_NAME = "sys.lumen.wake_name";
    /** wdt_extend/wdt_reset_chk (lumen_bootinfo.sh): sticky, cleared only by AC loss. */
    private static final String PROP_WDT_CHK = "sys.lumen.wdt_reset_chk";
    private static final String WDT_RESET = "pm51-wdt-reset";
    /** wdt_reset_chk after AC loss (an AC plug-in, never an unattended reset). */
    private static final String WDT_NO_RESET = "no-pm-wdt-reset";
    /** bootstat: init's persisted reason of the last orderly reboot / shutdown, else the bootloader's. */
    private static final String PROP_LAST_REASON = "sys.boot.reason.last";
    /** 2001-01-01 UTC: an RTC before this was reset (AC loss). */
    private static final long RTC_VALID_WALL = 978_307_200_000L;
    /** A check that a process started again still owes runs only this soon after boot. */
    private static final long LATE_CHECK_MAX_MS = 10 * 60_000L;
    /** After a power off of ours: the reset must come this soon (wall clock). */
    static final long OFF_RESET_WINDOW_MS = 240_000;
    static final int MAX_CONSECUTIVE = 2;

    /** How the boot before ended: its power state, null = not known to this process. */
    private static volatile String sPrevState;
    /** Wall clock of its power-off request, -1 = none. */
    private static volatile long sPrevOffWall = -1;
    /** It ended through ShutdownThread (ACTION_SHUTDOWN) or the power menu's Restart. */
    private static volatile boolean sPrevOrderly;
    /** The check is queued or has run in this process (thread of the marks). */
    private static boolean sQueued;

    private BootDark() { }

    /**
     * Process start. ACTION_SHUTDOWN (ShutdownThread, an ordered broadcast that waits for this receiver) marks the boot as
     * ended orderly: a framework reboot or power-off, never a reset of the kernel or the vendor.
     */
    static void install(Context app) {
        try {
            app.registerReceiver(new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) {
                    if (i != null && Intent.ACTION_SHUTDOWN.equals(i.getAction())) orderly("ACTION_SHUTDOWN");
                }
            }, new IntentFilter(Intent.ACTION_SHUTDOWN), null, PowerMarks.worker(), Context.RECEIVER_EXPORTED);
        } catch (Throwable t) {
            Log.w(TAG, "shutdown watch register: " + t);
        }
    }

    /**
     * This boot ends orderly: the restart or the power off follows at once. Any thread, synchronous.
     */
    static void orderly(String why) {
        if (!PowerMarks.installed()) return;
        String boot = Hal.bootId();
        if (boot == null || boot.isEmpty()) return;
        PowerMarks.writeNow(e -> e.putString(K_ORDERLY_BOOT, boot).putString(K_ORDERLY_WHY, why));
        Log.i(TAG, "orderly shutdown / reboot marked (" + why + ")");
    }

    /** False: it is not on the disk, so the next boot does not know. */
    static boolean nextBootDark(boolean dark) { return PowerMarks.writeNow(e -> e.putBoolean(K_DARK_NEXT, dark)); }

    /** The first start of the app in a boot: how the boot before ended. */
    static void firstStart(PowerMarks.Last last, SharedPreferences p) {
        String orderlyBoot = p.getString(K_ORDERLY_BOOT, "");
        sPrevState = last.state.isEmpty() ? "unknown" : last.state;
        sPrevOffWall = PowerMarks.OFF.equals(last.state) ? last.offWall : -1;
        sPrevOrderly = !last.boot.isEmpty() && last.boot.equals(orderlyBoot);
        Log.i(TAG, "previous boot ended in power state '" + sPrevState + "' (" + last.why + ")"
                + (sPrevOrderly ? ", orderly shutdown / reboot" : ", no orderly shutdown seen"));
    }

    /** What {@link #firstStart} saw, for a later process of this boot. */
    static void keepFor(SharedPreferences.Editor e, String boot) {
        e.putString(K_PREV_FOR, boot).putString(K_PREV_STATE, sPrevState).putLong(K_PREV_OFF_WALL, sPrevOffWall).putBoolean(K_PREV_ORDERLY, sPrevOrderly);
    }

    /** The app started again in {@code boot}: true when the check of this boot is still owed. */
    static boolean startedAgain(SharedPreferences p, String boot) {
        if (!boot.equals(p.getString(K_PREV_FOR, "")) || boot.equals(p.getString(K_CHECKED, ""))) {
            sPrevState = null;
            return false;
        }
        String prev = p.getString(K_PREV_STATE, "");
        sPrevState = prev.isEmpty() ? "unknown" : prev;
        sPrevOffWall = p.getLong(K_PREV_OFF_WALL, -1);
        sPrevOrderly = p.getBoolean(K_PREV_ORDERLY, false);
        if (!"1".equals(SystemProperties.get("sys.boot_completed", "")) || SystemClock.elapsedRealtime() >= LATE_CHECK_MAX_MS) return false;
        Log.w(TAG, "process restarted before this boot's boot-dark check: running it now");
        return true;
    }

    /**
     * BOOT_COMPLETED, or the start of a process that still owes the check: once per boot id. {@code standBy} for a boot
     * after an update restart, {@code powerOff} (with the reason) after an unattended reset; both on the thread of the marks.
     */
    static void check(Runnable standBy, Consumer<String> powerOff) {
        PowerMarks.worker().post(() -> {
            if (sQueued) return;
            sQueued = true;
            if (darkBootAsked()) standBy.run();
            else check(powerOff, 0);
        });
    }

    /**
     * The boot before restarted for an update in place of its sleep: this boot goes dark at once (the light off, then STR as
     * soon as the gate allows it; an unconfirmed slot keeps the lamp-only standby until the health gate marked it).
     */
    private static boolean darkBootAsked() {
        try {
            if (!PowerMarks.read().getBoolean(K_DARK_NEXT, false)) return false;
        } catch (Throwable t) {
            Log.w(TAG, "dark boot marker: " + t);
            return false;
        }
        nextBootDark(false);
        Log.i(TAG, "boot after an update restart that replaced STR: going dark again");
        String boot = Hal.bootId();
        if (boot != null) PowerMarks.writeNow(e -> e.putString(K_CHECKED, boot));
        return true;
    }

    private static void check(Consumer<String> powerOff, int tries) {
        String reason = SystemProperties.get(PROP_BOOT_REASON, "");
        if (reason.isEmpty() && tries < 30) {
            PowerMarks.worker().postDelayed(() -> check(powerOff, tries + 1), 1_000);
            return;
        }
        String wake = SystemProperties.get(PROP_WAKE_NAME, "");
        String wdt = SystemProperties.get(PROP_WDT_CHK, "");
        String last = SystemProperties.get(PROP_LAST_REASON, "");
        String prev = sPrevState;
        long now = System.currentTimeMillis();
        long sinceOff = sPrevOffWall > 0 ? now - sPrevOffWall : -1;
        String dark = unattended(prev, sPrevOrderly, sinceOff, reason, wake, wdt, last, now);
        Log.i(TAG, "boot: reason=" + orUnknown(reason) + " wake=" + orUnknown(wake) + " wdt_reset_chk=" + orUnknown(wdt) + " last_reason=" + orUnknown(last)
                + " previous state=" + prev + (sPrevOrderly ? " (orderly shutdown marked)" : "")
                + (PowerMarks.OFF.equals(prev) ? " (" + (sinceOff >= 0 ? sinceOff / 1000 + " s since its power-off" : "power-off time unknown") + ")" : "")
                + (now >= RTC_VALID_WALL ? "" : " RTC reset") + (WDT_NO_RESET.equals(wdt) ? " (AC plug-in)" : "")
                + (dark != null ? " -> UNATTENDED RESET (" + dark + ")" : ""));
        if (prev == null) {
            Log.w(TAG, "boot-dark: previous boot's state unknown in this process: no check");
            return;
        }
        int count;
        try {
            count = count(dark);
        } catch (Throwable t) {
            Log.w(TAG, "boot-dark marker: " + t);
            return;
        }
        if (count > 0) {
            powerOff.accept("unattended reset (boot_reason " + reason + ", no wake source, " + wdt + ", " + dark + ", boot-dark #" + count + ")");
        }
    }

    private static String orUnknown(String s) { return s.isEmpty() ? "?" : s; }

    /** Why this boot is a reset that nobody asked for while the projector was dark, null when it is not. */
    static String unattended(String prev, boolean orderlyMark, long sinceOffMs, String reason, String wake, String wdt, String last, long wallNow) {
        boolean f1 = reason.equalsIgnoreCase("0xF1");
        boolean byItself = "(null)".equals(wake) && WDT_RESET.equals(wdt);
        if (PowerMarks.STANDBY.equals(prev) || PowerMarks.SLEEP.equals(prev)) {
            boolean reset = (f1 || reason.equalsIgnoreCase("0xD1")) && byItself && wallNow >= RTC_VALID_WALL;
            return reset && !orderlyMark && !orderlyInit(last) ? "reset during " + prev + " (no orderly shutdown)" : null;
        }
        boolean soon = PowerMarks.OFF.equals(prev) && sinceOffMs >= 0 && sinceOffMs <= OFF_RESET_WINDOW_MS;
        return soon && f1 && byItself ? "reset " + sinceOffMs / 1000 + " s after our power-off" : null;
    }

    /** init's persisted reason of an orderly reboot / shutdown (bootstat sys.boot.reason.last). */
    private static boolean orderlyInit(String last) {
        return last.startsWith("reboot,") || last.startsWith("shutdown,") || last.equals("shutdown") || last.equals("bootloader")
                || last.equals("recovery") || last.equals("fastboot");
    }

    /** Which power-off in a row this one is, 0 for none: a normal boot, or one that must stay on. */
    private static int count(String dark) {
        SharedPreferences p = PowerMarks.read();
        String boot = Hal.bootId();
        if (boot != null && boot.equals(p.getString(K_CHECKED, ""))) {
            Log.w(TAG, "boot-dark: already checked in this boot");
            return 0;
        }
        if (boot != null) p.edit().putString(K_CHECKED, boot).commit();
        if (dark == null) {
            if (p.getInt(K_COUNT, 0) != 0) p.edit().putInt(K_COUNT, 0).commit();
            return 0;
        }
        if ("0".equals(SystemProperties.get(PROP_SWITCH, ""))) {
            Log.w(TAG, "boot-dark: disabled by " + PROP_SWITCH + "=0");
            return 0;
        }
        if (StrGate.otaSlotUnmarkedRaw()) {
            // a boot loop of a new slot must not look like "the projector stays off"; the health gate has to run (it marks
            // the slot or rolls back)
            Log.w(TAG, "boot-dark: skipped, the running slot is an update not confirmed yet");
            return 0;
        }
        if (boot != null && boot.equals(p.getString(K_CHECKED_THIS, ""))) {
            Log.w(TAG, "boot-dark: already tried in this boot");
            return 0;
        }
        int count = p.getInt(K_COUNT, 0);
        if (count >= MAX_CONSECUTIVE) {
            Log.w(TAG, "boot-dark: " + count + " power-offs in a row did not stay off: staying on (the counter resets at the next normal boot)");
            return 0;
        }
        if (!PowerMarks.writeNow(e -> e.putString(K_CHECKED_THIS, boot == null ? "" : boot).putInt(K_COUNT, count + 1))) {
            // uncounted, each boot would be the first power-off, and nobody could turn the projector on any more
            Log.w(TAG, "boot-dark: the count is not on the disk: staying on");
            return 0;
        }
        return count + 1;
    }
}
