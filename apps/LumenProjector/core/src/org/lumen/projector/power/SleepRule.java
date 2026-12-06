// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import android.content.Context;
import android.os.SystemProperties;
import android.provider.Settings;

import org.lumen.projector.Family;

/**
 * MODULE "power": sleep or power off, the one stock rule of every family whose stock framework has it. Stock
 * (PowerManagerService of the family's stock system, the family adapter's Family.sleepRule names the stock file and
 * lines): every sleep of the stock window manager reaches goToSleep with the vendor's own reason 100 (other reasons
 * press the power key, which leads there too), and that goToSleep asks getShutdownMode first. Its portable part
 * powers the projector off instead of the STR sleep while the user setup is not complete (Secure user_setup_complete
 * 0) or once this boot's STR count strSuspendCnt has reached strMaxCount: strSuspendCnt is 1 at boot and grows by one
 * in the STR prepare of every sleep that stays a sleep, strMaxCount is the family's property read once at boot (Stock:
 * its name and its value when unset, the family's data). So with a limit of N the Nth sleep of a boot is a cold power
 * off. A family whose stock has no such rule answers null (every sleep stays a sleep). Stock's other reasons are not Lumen's to
 * read: an update ready (Lumen's updater restarts instead, OtaStateReceiver), the vendor's own OTA and temperature
 * props and the framework's pending broadcasts and false-wakeup alarm (no writer of them runs under Lumen).
 *
 * Lumen asks once per sleep ({@link Boot#decide}), where the host lets the projector go to STR: the Z9X, RS 20 and HB
 * in StandbyController (its STR request, the vendor prepare of a sleep Lumen starts, the STR gate of a sleep it did not
 * start), the Play 6 in its STR path and at SCREEN_OFF, the MT9681 family in its vendor sleep after the light standby
 * check (before the prepare of a sleep it starts, at SCREEN_OFF for one it did not). Every later ask of the
 * same sleep gets the same answer and counts nothing; a wake ({@link #woke}) ends the sleep. Never inside Lumen OS
 * Live: a power off there leaves Live for the stock system. Plain Java apart from {@link #decide(Context)}
 * (host-tested by test/power SleepRuleTest).
 */
public final class SleepRule {
    /** A family's stock facts: the property that holds the STR count limit and its value when unset. */
    public static final class Stock {
        public final String maxProp;
        public final int maxDefault;

        public Stock(String maxProp, int maxDefault) {
            this.maxProp = maxProp;
            this.maxDefault = maxDefault;
        }
    }

    /** What the rule reads on the unit. */
    public interface Inputs {
        /** The family's stock facts (Family.sleepRule), null = its stock has no such rule. */
        Stock stock();

        /** Lumen OS Live is running (ro.gsid.image_running=1). */
        boolean live();

        /** An integer property, {@code def} when unset or not a number (SystemProperties.getInt). */
        int prop(String name, int def);

        /** Secure user_setup_complete is not 0. */
        boolean setupComplete();
    }

    /** This boot's state: stock strSuspendCnt, strMaxCount and the answer of the sleep under way. Thread-safe. */
    public static final class Boot {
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
        public synchronized String decide(Inputs in) {
            if (mDecided) return mOff;
            String off = null;
            Stock s = in.stock();
            if (s != null && !in.live()) {
                if (mMax == null) mMax = in.prop(s.maxProp, s.maxDefault);
                off = verdict(mStrCount, mMax, in.setupComplete(), s.maxProp);
            }
            mDecided = true;
            mOff = off;
            if (off == null) mStrCount++;
            return off;
        }

        /** The projector is awake again: the next sleep gets its own answer. */
        public synchronized void woke() {
            mDecided = false;
            mOff = null;
        }

        /** Stock strSuspendCnt now (diagnostics, tests). */
        public synchronized int strCount() {
            return mStrCount;
        }
    }

    /**
     * getShutdownMode's portable part: why the sleep is a power off, null = STR. {@code strCount}: strSuspendCnt;
     * {@code max}: strMaxCount (any value, as stock: 0 or less powers off at every sleep).
     */
    static String verdict(int strCount, int max, boolean setupComplete, String maxProp) {
        if (!setupComplete) return "the user setup is not complete";
        if (strCount >= max) return "STR count " + strCount + " of this boot reached " + maxProp + " " + max;
        return null;
    }

    private static final Boot BOOT = new Boot();

    private SleepRule() {}

    /** Any thread: the answer for the sleep under way on this unit ({@link Boot#decide}), null = STR. */
    public static String decide(Context c) {
        return BOOT.decide(inputs(c));
    }

    /** Any thread: the projector is awake again (SCREEN_ON, a standby that ended without STR). */
    public static void woke() {
        BOOT.woke();
    }

    /** The unit's reads: the family's stock facts, the Live mark, the property and the setup flag. */
    static Inputs inputs(final Context c) {
        return new Inputs() {
            @Override public Stock stock() { return Family.sleepRule(); }

            @Override public boolean live() { return "1".equals(SystemProperties.get("ro.gsid.image_running", "")); }

            @Override public int prop(String name, int def) { return SystemProperties.getInt(name, def); }

            @Override public boolean setupComplete() {
                return c == null || Settings.Secure.getInt(c.getContentResolver(), "user_setup_complete", 0) != 0;
            }
        };
    }
}
