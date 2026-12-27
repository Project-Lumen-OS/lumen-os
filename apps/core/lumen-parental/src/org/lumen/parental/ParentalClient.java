// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.parental;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * The side of every other app to Lumen Home's ParentalProvider (apps/home, it holds the state) and the contract
 * both sides read. Binder calls: worker thread, but for {@link #open} and {@link #limited}, which ask nobody.
 */
public final class ParentalClient {
    /** The contract of Lumen Home's ParentalProvider: its authority, call() methods and result keys. */
    public static final String AUTHORITY = "org.lumen.parental";
    public static final String STATE = "state", SET = "set", CHECK_PIN = "check_pin", SET_PIN = "set_pin";
    /** arg: the key of the app, extra THEN: the intent that starts it. ASKED: the password screen is up and starts it. */
    public static final String START = "start";
    /** The same of the HDMI viewer, which is about to show the input: it takes the entry that the password has given ({@link Opening}). */
    public static final String ENTER = "enter";
    /** arg: the key whose viewer is gone. */
    public static final String LEFT = "left";
    public static final String OK = "ok", VALUE = "value", HAS_PIN = "has_pin", THEN = "then", ASKED = "asked";

    /** So long a question at the door waits for Lumen Home, whose process may have to start first. */
    static final long WAIT_MS = 10_000;

    private static final Uri URI = Uri.parse("content://" + AUTHORITY);
    /** One thread for each question that is out, for a Home that hangs must not hold back the next one. */
    private static final ExecutorService CALLS = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "lumen-door");
        t.setDaemon(true);
        return t;
    });
    /** The mark of this start of Android, once it was read. */
    private static volatile String kernel;

    private ParentalClient() {}

    /** Lumen Home answers the parental controls on this image. */
    public static boolean present(Context c) {
        return c.getPackageManager().resolveContentProvider(AUTHORITY, 0) != null;
    }

    /** The state without the password, null when Home does not answer. */
    public static ParentalState read(Context c) {
        Bundle b = call(c, STATE, null, null);
        return b == null || !b.getBoolean(OK) ? null : ParentalSettings.read(b.getString(STATE));
    }

    public static boolean set(Context c, String key, String value) {
        Bundle v = new Bundle();
        v.putString(VALUE, value);
        return ok(call(c, SET, key, v));
    }

    public static boolean checkPin(Context c, String keys) {
        return ok(call(c, CHECK_PIN, keys, null));
    }

    /** A new password, the lock on. */
    public static boolean setPin(Context c, String keys) {
        return ok(call(c, SET_PIN, keys, null));
    }

    // ------------------------------------------------------------------ the door

    /**
     * True when the lock has nothing against {@code key}, known at once and without Lumen Home ({@link LockSign}): the way of nearly every start, and
     * of every one on an image without Home. False: {@link #door} has to be asked. Any thread, also the main one.
     */
    public static boolean open(Context c, String key) {
        String sign = sign(c);
        return sign == null ? !present(c) : LockSign.open(sign, bootMark(c), key);
    }

    /** Lumen Home has said since the last factory reset how the lock stands. */
    public static boolean signed(Context c) { return sign(c) != null; }

    /** The time that the parent has set is used up, or the lock is being changed: what was let in before has to ask again. Any thread. */
    public static boolean limited(Context c) { return LockSign.limited(sign(c)); }

    private static String sign(Context c) {
        try {
            return Settings.Global.getString(c.getContentResolver(), LockSign.SETTING);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * The one door for every start of an app or an input that does not begin in Home: the voice, a key of the remote, the network, HDMI. Asked right
     * before {@code then} is started. Without a say of the lock it answers at once ({@link #open}). Else Home answers out of its memory; when its
     * process has ended it has to start first, and one that does not answer at all is waited for {@link #WAIT_MS}. So not on the main thread.
     * {@code key}: the package of the app, or {@link ParentalRules#INPUT_PREFIX} and the id of an input (of the HDMI port, also for a device on it).
     */
    public static Door door(Context c, String key, Intent then) { return ask(c, START, key, then); }

    /** {@link #door} of the HDMI viewer itself, the last one on every way to an input. */
    public static Door enter(Context c, String key, Intent then) { return ask(c, ENTER, key, then); }

    /** The viewer that was let in for {@code key} is gone. Any thread: it waits for nobody. */
    public static void left(Context c, String key) { CALLS.execute(() -> call(c, LEFT, key, null)); }

    private static Door ask(Context c, String method, String key, Intent then) {
        if (open(c, key)) return Door.OPEN;
        if (!present(c)) return Door.UNKNOWN;                      // Home had set the lock and was switched off since: no way around it
        Bundle v = new Bundle();
        v.putParcelable(THEN, then);
        return within(CALLS.submit(() -> answer(c, method, key, v)));
    }

    private static Door answer(Context c, String method, String key, Bundle v) {
        Bundle b = call(c, method, key, v);
        if (ok(b)) return b.getBoolean(ASKED) ? Door.ASKED : Door.OPEN;
        if (b == null) return Door.UNKNOWN;
        // Home answers and has no door: that of an image older than this app, which came through the Store. It tells its state, and can put no
        // password screen up for us
        ParentalState s = read(c);
        return s != null && !ParentalRules.asksAnOlderHome(s, key, System.currentTimeMillis()) ? Door.OPEN : Door.UNKNOWN;
    }

    private static Door within(Future<Door> answer) {
        try {
            return answer.get(WAIT_MS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException e) {
            // Home is not there or hangs: nobody knows
        }
        return Door.UNKNOWN;
    }

    /**
     * This start of Android, for Home and for whoever reads {@link LockSign}: the mark of the kernel, which is there before any service has counted
     * the start. Where it cannot be read, Android's count.
     */
    public static String bootMark(Context c) {
        String mark = kernel;
        if (mark == null) {
            try (BufferedReader r = new BufferedReader(new FileReader("/proc/sys/kernel/random/boot_id"))) {
                mark = r.readLine();
            } catch (IOException e) {
                // the count, below
            }
            kernel = mark = mark == null ? "" : mark.trim();
        }
        if (!mark.isEmpty()) return mark;
        try {
            return "start " + Settings.Global.getInt(c.getContentResolver(), Settings.Global.BOOT_COUNT, 0);
        } catch (RuntimeException e) {
            return "start";
        }
    }

    private static boolean ok(Bundle b) {
        return b != null && b.getBoolean(OK);
    }

    private static Bundle call(Context c, String method, String arg, Bundle extras) {
        try {
            return c.getContentResolver().call(URI, method, arg, extras);
        } catch (RuntimeException e) {
            return null;
        }
    }
}
