// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.parental;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.function.Predicate;

/**
 * The child lock as Lumen Home uses it: the state in Home's device protected preferences, which apps Home shows, which
 * launches ask the password, the power on password and child mode, the time limit watch. One process (Home), so a
 * plain synchronized load and save. How the lock stands is also said to every app of Lumen ({@link LockSign}), so that a start that it has nothing
 * against waits for nobody.
 */
public final class Parental {
    static final String TAG = "LumenParental";
    /** {@code boot_mark} is taken: Lumen up to 1.0.10 kept a number there at every start. */
    private static final String PREFS = "lumen_parental", K_STATE = "state", K_BOOT = "boot_id", K_UNLOCKED = "boot_unlocked";
    /** What the password has let in. It lives as long as this process. */
    static final Opening OPENING = new Opening();

    private Parental() {}

    private static SharedPreferences prefs(Context c) {
        return c.createDeviceProtectedStorageContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static synchronized ParentalState load(Context c) {
        return ParentalState.decode(prefs(c).getString(K_STATE, null));
    }

    /**
     * The one way to change the state: read, changed and kept in one step, for the time watch counts on one thread while the parent's page
     * writes on another. {@code how} says whether there is something to keep. The state after it.
     */
    public static synchronized ParentalState change(Context c, Predicate<ParentalState> how) {
        ParentalState s = load(c);
        if (how.test(s)) keep(c, s, false);
        return s;
    }

    /**
     * {@link #change} for whoever has to know that it is done: true when the state is on the disk and every app has been told. Otherwise the lock
     * stands as before. Not on the main thread, it waits for the disk.
     */
    static synchronized boolean write(Context c, Predicate<ParentalState> how) {
        ParentalState s = load(c);
        if (!how.test(s)) return false;
        OPENING.close();                                                         // the password was typed for the lock as it was
        return keep(c, s, true);
    }

    /** First nobody may rely on the old sign any more, then the state is kept, then the new sign: whoever starts something in between asks Home. */
    private static boolean keep(Context c, ParentalState s, boolean sure) {
        String before = prefs(c).getString(K_STATE, null);
        // who sets the password of the power on is there now: it is asked from the next start on
        if (s.bootPin && !ParentalState.decode(before).bootPin) prefs(c).edit().putBoolean(K_UNLOCKED, true).apply();
        String sign = sign(c, s);
        if (!sign.equals(told(c)) && !tell(c, LockSign.ASK) && sure) return false;
        SharedPreferences.Editor e = prefs(c).edit().putString(K_STATE, s.encode());
        boolean kept = true;
        if (!sure) e.apply();
        else if (!e.commit()) {
            kept = false;
            prefs(c).edit().putString(K_STATE, before).apply();
            sign = sign(c, load(c));
        }
        tell(c, sign);                                                           // not told: it stays with the question to Home
        return kept;
    }

    private static String sign(Context c, ParentalState s) {
        return LockSign.of(s, ParentalClient.bootMark(c), prefs(c).getBoolean(K_UNLOCKED, false),
                ParentalRules.state(s, System.currentTimeMillis()) != LimitState.FREE);
    }

    private static String told(Context c) {
        try {
            return Settings.Global.getString(c.getContentResolver(), LockSign.SETTING);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static boolean tell(Context c, String sign) {
        if (sign.equals(told(c))) return true;
        try {
            return Settings.Global.putString(c.getContentResolver(), LockSign.SETTING, sign);
        } catch (RuntimeException e) {
            Log.w(TAG, "the sign of the lock is not written: " + e);
            return false;
        }
    }

    public static boolean visible(Context c, String key) { return ParentalRules.visible(load(c), key); }

    /**
     * Before {@code key} is opened, from Home or through its door: false = open it now; true = the password screen is up and opens {@code then}
     * after the right password.
     */
    public static boolean guard(Context c, String key, Intent then) { return guard(c, key, then, false); }

    /** {@code viewer}: the HDMI viewer asks, right before it shows the input {@code key}. */
    static boolean guard(Context c, String key, Intent then, boolean viewer) {
        ParentalState s = now(c);
        boolean locked = locked(c, s), limit = ParentalRules.state(s, System.currentTimeMillis()) != LimitState.FREE;
        if (!ParentalRules.asks(s, key, locked, limit)) {
            if (!OPENING.lasts(key)) OPENING.end();
            return false;
        }
        if (!locked && !limit && (viewer ? OPENING.take(key, SystemClock.elapsedRealtime()) : OPENING.lasts(key))) return false;
        PinActivity.ask(c, locked ? PinActivity.BOOT : PinActivity.VERIFY, key, then);
        return true;
    }

    /** The state now, whoever comes first after a power on: child mode as the parent chose, the power on password not typed yet. */
    private static synchronized ParentalState now(Context c) {
        String boot = ParentalClient.bootMark(c);
        // the mark of the kernel: a clock that the network sets after the start is no new power on
        if (!boot.equals(prefs(c).getString(K_BOOT, null))) {
            prefs(c).edit().putString(K_BOOT, boot).putBoolean(K_UNLOCKED, false).apply();
            ParentalState s = change(c, x -> {
                ParentalRules.boot(x);
                return true;
            });
            Log.i(TAG, "power on: lock " + s.lockOn + ", child mode " + s.childMode + ", password " + s.bootPin);
        }
        ParentalState s = load(c);
        tell(c, sign(c, s));
        return s;
    }

    /** The password of the power on is still to be typed. */
    private static boolean locked(Context c, ParentalState s) { return s.lockOn && s.bootPin && !prefs(c).getBoolean(K_UNLOCKED, false); }

    /** Home in front: once per power on child mode and the power on password; the time watch while controls act. */
    public static void onHomeResume(Activity a) {
        OPENING.end();
        ParentalState s = now(a);
        if (locked(a, s)) {
            PinActivity.boot(a);
            return;
        }
        if (ParentalRules.controlled(s)) UsageService.start(a);
    }

    static synchronized void bootUnlocked(Context c) {
        prefs(c).edit().putBoolean(K_UNLOCKED, true).apply();
        tell(c, sign(c, load(c)));
    }

    /** The right password was typed on the way to {@code key}: a time that is used up goes on, and the way is free once. */
    static void unlocked(Context c, String key) {
        long now = System.currentTimeMillis();
        change(c, s -> {
            if (ParentalRules.state(s, now) == LimitState.FREE) return false;
            ParentalRules.unlockLimit(s, now);
            return true;
        });
        OPENING.give(key, SystemClock.elapsedRealtime());
    }

    static int today() { return Integer.parseInt(new SimpleDateFormat("yyyyMMdd", Locale.US).format(new Date())); }
}
