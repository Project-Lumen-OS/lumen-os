// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.testkit;

import static org.robolectric.Shadows.shadowOf;

import android.os.Looper;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.time.Duration;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

import org.robolectric.shadows.ShadowSystemClock;

/**
 * The process of an app that keeps its state in static fields, in a Robolectric test in virtual time: it ends and starts
 * again as on a device, with nothing left but what it stored. Keep one in a static field of the test, so that the fields are
 * seen before the first start, and give the test classes of its own with {@code @Config(instrumentedPackages = OWN_CLASSES)}:
 * tests with an equal configuration share the classes of the app and what is in their fields.
 */
public final class AppProcess {
    /** The name of no package: it only makes the configuration of a test another one. */
    public static final String OWN_CLASSES = "classes.of.its.own";

    private static final int ROUNDS = 1_000;

    private final Map<Field, Object> fresh = new LinkedHashMap<>();

    /** The classes whose static fields a new process has anew (a final object in one keeps its content). */
    public AppProcess(Class<?>... classes) {
        try {
            for (Class<?> c : classes) {
                for (Field f : c.getDeclaredFields()) {
                    if (!Modifier.isStatic(f.getModifiers()) || Modifier.isFinal(f.getModifiers()) || f.isSynthetic()) continue;
                    f.setAccessible(true);
                    fresh.put(f, f.get(null));
                }
            }
        } catch (IllegalAccessException e) {
            throw new AssertionError(e);
        }
    }

    /** The process ends: its threads, what waits on the main thread, its fields. */
    public void end() {
        for (Looper l : HeldThreads.all()) l.quit();
        new android.os.Handler(Looper.getMainLooper()).removeCallbacksAndMessages(null);
        try {
            for (Map.Entry<Field, Object> e : fresh.entrySet()) e.getKey().set(null, e.getValue());
        } catch (IllegalAccessException e) {
            throw new AssertionError(e);
        }
    }

    /** The threads of these names end: the app makes them anew at each start, and those of a test before would only be in the way. */
    public static void quit(String... names) {
        for (Looper l : HeldThreads.all()) if (Arrays.asList(names).contains(l.getThread().getName())) l.quit();
    }

    /**
     * The threads of the app run by themselves until the end of the test ({@link HeldThreads}): for one over real downloads and sockets, whose
     * threads nobody can hold. It waits for what it asks about, with a limit that only a hang reaches.
     */
    public static void threadsRun() { HeldThreads.letAllRun(); }

    /**
     * Every thread does what is due now, and what follows from it: first the main thread, then the others in the order in which they were made
     * ({@link HeldThreads}), until none has anything left. A window that waits for its next frame holds the main thread back until then.
     *
     * @return whether a thread other than the main one had anything to do
     */
    public static boolean settle() {
        int rounds = 0;
        do {
            shadowOf(Looper.getMainLooper()).idle();
            if (Turns.round()) rounds++;
            else if (!Turns.open()) return rounds > 0;
        } while (rounds < ROUNDS);
        throw new AssertionError("the threads of the app find no end: " + HeldThreads.all());
    }

    /** {@code ms} go by in steps of {@code step}. */
    public static void run(long ms, long step) {
        settle();
        for (long t = 0; t < ms; t += step) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(Math.min(step, ms - t)));
            settle();
        }
    }
}
