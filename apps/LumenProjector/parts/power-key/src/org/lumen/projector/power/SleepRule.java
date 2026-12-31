// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.Context;
import android.os.SystemProperties;

import org.lumen.system.FirstSetup;

/**
 * Sleep or power off, the one rule of the XGIMI stock. Stock (PowerManagerService): every sleep
 * of the stock window manager reaches goToSleep with the vendor's own reason 100 (other reasons press the power key,
 * which leads there too), and that goToSleep asks getShutdownMode first. Its portable part powers the projector off
 * instead of the STR sleep while the user setup is not complete ({@link FirstSetup}) or once this boot's STR
 * count strSuspendCnt has reached strMaxCount: strSuspendCnt is 1 at boot and grows by one in the STR prepare of every
 * sleep that stays a sleep, strMaxCount is {@link #LIMIT} read once at boot. So with a limit of N the Nth sleep of a boot
 * is a cold power off. Stock's other reasons are not Lumen's to read: an update ready (Lumen's updater restarts instead,
 * UpdateRestart), the vendor's own OTA props and the framework's pending broadcasts and false-wakeup
 * alarm (no writer of them runs under Lumen).
 *
 * <p>One reason more is there while the projector is about to turn itself off for the heat ({@link #noMoreSleep}). An app of the stock (XRMService) sets
 * sys.xgimi.xrm.temperature_err at the event of the vendor and leaves it for the rest of the boot, and getShutdownMode reads it: a press of the power key during the warning is the
 * power off, and so is every other sleep. It counts in Lumen OS Live and during an update too, where the projector would have to turn off all the same.
 *
 * <p>The same property, the same 15 and the same two conditions are in the stock of every XGIMI line. No model sets the property, only
 * factory boards do (0). The adapter of a maker whose stock has no such rule does not ask here.
 *
 * <p>Lumen asks once per sleep ({@link Boot#decide}), where the adapter lets the projector go to STR: before the vendor's
 * prepare of a sleep that Lumen starts, at SCREEN_OFF for one that it did not. Every later ask of the same sleep gets the same answer and counts nothing; a wake ({@link #woke}) ends the sleep. Never inside Lumen OS
 * Live: a power off there leaves Live for the stock system. Never while an update is at work ({@link UpdateBusy}): it would
 * be cut off in the middle of its write.
 */
public final class SleepRule {
    /** Stock's limit of STR sleeps in one boot, and its value when unset. */
    static final String LIMIT = "persist.xgimi.max_str_cnt";
    static final int LIMIT_UNSET = 15;

    /** What the rule reads on the unit. */
    interface Inputs {
        /** Lumen OS Live is running (ro.gsid.image_running=1). */
        boolean live();

        /** An update of the system is at work. */
        boolean updating();

        /** {@link #LIMIT}. */
        int limit();

        /** The first setup is over. */
        boolean setupComplete();
    }

    /** This boot's state: stock strSuspendCnt, strMaxCount and the answer of the sleep under way. Thread-safe. */
    static final class Boot {
        /** Stock strSuspendCnt: 1 at boot, +1 by every sleep that stays a sleep. */
        private int mStrCount = 1;
        /** Stock strMaxCount: read at the first ask, as stock reads it once in its constructor. */
        private Integer mMax;
        private boolean mDecided;
        private String mOff;

        /**
         * The answer for the sleep under way: null = the STR sleep (counted now, as stock's prepare), else why it
         * is a power off. Asked again before {@link #woke}, the same answer, nothing counted.
         */
        synchronized String decide(Inputs in) {
            if (mDecided) return mOff;
            String off = null;
            if (!in.live() && !in.updating()) {
                if (mMax == null) mMax = in.limit();
                off = verdict(mStrCount, mMax, in.setupComplete());
            }
            mDecided = true;
            mOff = off;
            if (off == null) mStrCount++;
            return off;
        }

        /** The projector is awake again: the next sleep gets its own answer. */
        synchronized void woke() {
            mDecided = false;
            mOff = null;
        }

        /** Stock strSuspendCnt now. */
        synchronized int strCount() {
            return mStrCount;
        }
    }

    /**
     * getShutdownMode's portable part: why the sleep is a power off, null = STR. {@code strCount}: strSuspendCnt;
     * {@code max}: strMaxCount (any value, as stock: 0 or less powers off at every sleep).
     */
    static String verdict(int strCount, int max, boolean setupComplete) {
        if (!setupComplete) return "the user setup is not complete";
        if (strCount >= max) return "STR count " + strCount + " of this boot reached " + LIMIT + " " + max;
        return null;
    }

    private static final Boot BOOT = new Boot();
    /** Why no sleep of this boot stays one, null while they may. */
    private static volatile String sEnd;

    private SleepRule() {}

    /** Any thread: the answer for the sleep under way on this unit ({@link Boot#decide}), null = STR. */
    public static String decide(Context c) {
        String end = sEnd;
        return end != null ? end : BOOT.decide(inputs(c));
    }

    /** Any thread: from now on every sleep of this boot is a power off, {@code why}. */
    static void noMoreSleep(String why) { sEnd = why; }

    /** Why it is, null while the projector may sleep. */
    static String noMoreSleep() { return sEnd; }

    /** Any thread: the projector is awake again (SCREEN_ON, a standby that ended without STR). */
    public static void woke() {
        BOOT.woke();
    }

    /** The unit's reads: the Live mark, the property and the setup flag. */
    static Inputs inputs(final Context c) {
        return new Inputs() {
            @Override public boolean live() { return "1".equals(SystemProperties.get("ro.gsid.image_running", "")); }

            @Override public boolean updating() { return UpdateBusy.now(); }

            @Override public int limit() { return SystemProperties.getInt(LIMIT, LIMIT_UNSET); }

            @Override public boolean setupComplete() {
                return c == null || FirstSetup.done(c);
            }
        };
    }
}
