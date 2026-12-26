// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.lumen.projector.Hal;
import org.lumen.projector.SafeHandler;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * What the standby keeps for the next start of the app and for the next boot, in the preferences lumen_power: the power state
 * with its boot, and the marks of {@link QuietSession}, {@link MotionHold} and {@link BootDark}. Every mark is written with
 * commit() on the thread lumen-standby, in the order it was asked for: it must survive a sudden reset. Any thread.
 */
final class PowerMarks {
    private static final String TAG = "LumenStandby";
    static final String ACTIVE = "active", STANDBY = "standby", SLEEP = "sleep", OFF = "off";

    private static final String PREFS = "lumen_power";
    private static final String K_STATE = "pw_state";
    private static final String K_BOOT = "pw_boot";
    private static final String K_DEADLINE = "pw_deadline_elapsed";
    private static final String K_REASON = "pw_reason";
    /** Wall clock (ms) of our last power-off request (deadline, boot-dark, power menu); -1 = none. */
    private static final String K_OFF_WALL = "pw_off_wall";
    /** A commit takes some ten milliseconds. The standby does not wait longer for a disk that hangs. */
    private static final long DISK_MS = 1_000;

    private static Context sApp;
    private static SafeHandler sWorker;

    private PowerMarks() { }

    static synchronized void install(Context app) {
        if (sApp != null) return;
        sWorker = SafeHandler.newThread("lumen-standby");
        sApp = app;
    }

    static boolean installed() { return sApp != null; }

    /** The thread of the marks; it also asks Android for our shutdown, after the mark of it. */
    static SafeHandler worker() { return sWorker; }

    static SharedPreferences read() { return sApp.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    /** On the thread of the marks. */
    static void write(Consumer<SharedPreferences.Editor> marks) {
        if (sWorker != null) sWorker.post(() -> writeNow(marks));
    }

    /** Back when every mark that was asked for is on disk: before the call that the last one is for. Not on the main thread. */
    static void onDisk() {
        if (sWorker == null || sWorker.isCurrentThread()) return;
        CountDownLatch done = new CountDownLatch(1);
        if (!sWorker.post(done::countDown)) return;
        try {
            if (!done.await(DISK_MS, TimeUnit.MILLISECONDS)) Log.w(TAG, "the marks are still not on disk");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** At once: the caller shuts down or restarts next. */
    static void writeNow(Consumer<SharedPreferences.Editor> marks) {
        try {
            SharedPreferences.Editor e = read().edit();
            marks.accept(e);
            e.commit();
        } catch (Throwable t) {
            Log.w(TAG, "marks: " + t);
        }
    }

    /** The power state of this boot, with its deadline (elapsedRealtime, -1 = none). */
    static void state(String state, long deadline, String why) {
        final String boot = Hal.bootId();
        write(e -> state(e, state, boot, deadline, why));
    }

    static void state(SharedPreferences.Editor e, String state, String boot, long deadline, String why) {
        e.putString(K_STATE, state).putString(K_BOOT, boot == null ? "" : boot).putLong(K_DEADLINE, deadline).putString(K_REASON, why == null ? "" : why);
    }

    /** The power off that follows at once, with its time. */
    static void offNow(String why) {
        final String boot = Hal.bootId();
        writeNow(e -> {
            state(e, OFF, boot, -1, why);
            e.putLong(K_OFF_WALL, System.currentTimeMillis());
        });
    }

    /** The power state that the last process of the app, or the boot before, left. */
    static final class Last {
        final String state, boot, why;
        final long deadline, offWall;

        Last(SharedPreferences p) {
            state = p.getString(K_STATE, "");
            boot = p.getString(K_BOOT, "");
            why = p.getString(K_REASON, "");
            deadline = p.getLong(K_DEADLINE, -1);
            offWall = p.getLong(K_OFF_WALL, -1);
        }
    }
}
