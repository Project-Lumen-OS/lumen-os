// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.SharedPreferences;
import android.os.SystemClock;
import android.util.Log;

import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Marks of what is owed: a sound that is muted for a while, a light that is lower, a switch of the user that waits. Whoever takes such a thing
 * writes down first what has to come back, and takes it only when that is on the disk, for a power cut or a crash can come right after. So each
 * way to write a mark says whether it was kept, and one that was not leaves nothing behind: the values of before stand again, or the next start
 * would give back what nobody took.
 *
 * <p>A mark goes ({@link #paid}) after the vendor has taken the way back. If the disk refuses that, it is written again later: a mark that is too
 * old gives back once more, over what the user may have chosen since.
 *
 * <p>The protections of the eyes, the light, the motors and against heat ask for no mark.
 */
public final class Marks {
    private static final String TAG = "LumenMarks";
    /** How long somebody waits for the disk whom the vendor or a sleep waits for. A write takes some ten milliseconds. */
    public static final long WAIT_MS = 1_000;
    private static final long LOOK_MS = 20;
    /** What the disk refused is written again so often. */
    static final long AGAIN_MS = 30_000;
    private static final int TRIES = 20;

    private static SafeHandler sDisk;

    private Marks() { }

    /** On the disk when it returns true. False: {@code keys}, all that {@code mark} writes, are as before. Waits for the disk, so never on the main thread. */
    public static boolean keep(SharedPreferences file, Consumer<SharedPreferences.Editor> mark, String... keys) {
        Map<String, ?> before = file.getAll();
        try {
            SharedPreferences.Editor e = file.edit();
            mark.accept(e);
            if (e.commit()) return true;
            Log.w(TAG, String.join(", ", keys) + ": not on the disk");
        } catch (RuntimeException e) {
            Log.w(TAG, String.join(", ", keys) + ": " + e);
        }
        takeBack(file, before, keys);
        return false;
    }

    /** As {@link #keep}, for the main thread: written on a thread for the disk, and {@code kept} hears on the main thread whether it was. */
    public static void keepThen(SharedPreferences file, Consumer<SharedPreferences.Editor> mark, Consumer<Boolean> kept, String... keys) {
        post(() -> {
            boolean on = keep(file, mark, keys);
            Ui.main().post(() -> kept.accept(on));
        }, 0);
    }

    /** As {@link #keep}, and back after {@link #WAIT_MS} at the latest: a mark that is not there by then is not kept, and is taken back when it comes. */
    public static boolean keepSoon(SharedPreferences file, Consumer<SharedPreferences.Editor> mark, String... keys) {
        AtomicReference<Map<String, ?>> before = new AtomicReference<>();
        return within(r -> post(r, 0), () -> {
            before.set(file.getAll());
            return keep(file, mark, keys);
        }, () -> takeBack(file, before.get(), keys));
    }

    /**
     * What {@code write} says on the thread of {@code disk}, or false after {@link #WAIT_MS}. If it says true later than that, {@code late} runs there.
     * {@code disk} takes the work, false: it takes none. Not on that thread itself, which would wait for its own work.
     */
    public static boolean within(Predicate<Runnable> disk, BooleanSupplier write, Runnable late) {
        AtomicReference<Boolean> said = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        boolean queued = disk.test(() -> {
            try {
                boolean on = write.getAsBoolean();
                if (!said.compareAndSet(null, on) && on) late.run();
            } finally {
                done.countDown();
            }
        });
        if (!queued) return false;
        long end = SystemClock.uptimeMillis() + WAIT_MS;
        try {
            boolean there = false;
            while (!there && SystemClock.uptimeMillis() < end) there = done.await(LOOK_MS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (said.compareAndSet(null, false)) Log.w(TAG, "the disk does not answer: the mark is not kept");
        return said.get();
    }

    /** What was owed is given back: {@code gone} takes the mark away, at once for this process and soon on the disk. Any thread. */
    public static void paid(SharedPreferences file, Consumer<SharedPreferences.Editor> gone) {
        SharedPreferences.Editor e = file.edit();
        gone.accept(e);
        e.apply();
        writeAgain(file, 0);
    }

    /** The disk has refused something of {@code file}: it gets what this process knows, once more and again. Any thread. */
    public static void refused(SharedPreferences file) { writeAgain(file, AGAIN_MS); }

    private static void writeAgain(SharedPreferences file, long ms) { writeAgain(file, ms, 1); }

    /** An empty commit writes what the disk has not got yet, and says whether it has it now. */
    private static void writeAgain(SharedPreferences file, long ms, int attempt) {
        post(() -> {
            if (file.edit().commit()) return;
            if (attempt < TRIES) writeAgain(file, AGAIN_MS, attempt + 1);
            else Log.w(TAG, "the disk takes nothing: left to the next write");
        }, ms);
    }

    private static void takeBack(SharedPreferences file, Map<String, ?> before, String... keys) {
        paid(file, e -> {
            for (String k : keys) put(e, k, before.get(k));
        });
    }

    private static void put(SharedPreferences.Editor e, String key, Object v) {
        if (v instanceof Boolean) e.putBoolean(key, (Boolean) v);
        else if (v instanceof Integer) e.putInt(key, (Integer) v);
        else if (v instanceof Long) e.putLong(key, (Long) v);
        else if (v instanceof Float) e.putFloat(key, (Float) v);
        else if (v instanceof String) e.putString(key, (String) v);
        else e.remove(key);
    }

    /** Made anew when the one before has ended. */
    private static synchronized boolean post(Runnable r, long ms) {
        if (sDisk != null && sDisk.postDelayed(r, ms)) return true;
        sDisk = SafeHandler.newThread("lumen-marks");
        return sDisk.postDelayed(r, ms);
    }
}
