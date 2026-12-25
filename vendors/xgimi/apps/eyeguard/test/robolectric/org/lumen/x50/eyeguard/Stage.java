// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.File;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.xml.parsers.DocumentBuilderFactory;

import org.lumen.testkit.AppProcess;
import org.robolectric.Robolectric;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowPausedSystemClock;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.util.ReflectionHelpers;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Android around the app: it starts the windows that were asked for, stops what an opaque one hides, and ends those that
 * finish. Whether a window is opaque is what the manifest of the app says. {@link TheApp} is what the user watches.
 */
final class Stage {
    /** What the user watches, below everything of this app. */
    public static final class TheApp extends Activity { }

    /** Real seconds: nothing that a thread does here takes so long. */
    private static final long HANGS_S = 120;
    private static final String HAL = "lumen-eye-hal";

    /** The home screen, or any app that comes to the front. */
    public static final class Home extends Activity { }

    private static final class Entry {
        final ActivityController<? extends Activity> control;
        final boolean opaque;
        boolean started, resumed;

        Entry(ActivityController<? extends Activity> control, boolean opaque) {
            this.control = control;
            this.opaque = opaque;
        }
    }

    /** A sleep of a thread of the app lasts until {@link #run} has moved the clock so far; one of the test itself lets everybody work. */
    @Implements(SystemClock.class)
    public static class Clock extends ShadowPausedSystemClock {
        static volatile Stage stage;

        @Implementation
        protected static void sleep(long ms) {
            Stage mine = stage;
            if (!Looper.getMainLooper().isCurrentThread()) {
                if (mine == null) throw new IllegalStateException("the test is over");
                mine.sleeps(SystemClock.elapsedRealtime() + ms);
                return;
            }
            ShadowPausedSystemClock.sleep(ms);
            mine.work();
        }
    }

    private final Application app;
    private final List<Entry> stack = new ArrayList<>();                    // the top one last
    /** Who sleeps, and until when. */
    private final Map<Thread, Long> asleep = new HashMap<>();
    /** Android has no time: what is asked for is not started. */
    boolean busy;
    int starts;

    Stage(Application app) {
        this.app = app;
        Clock.stage = this;
        // the process is new
        ReflectionHelpers.setStaticField(Cover.class, "sBlank", false);
        ReflectionHelpers.setStaticField(Cover.class, "sPerson", false);
        ReflectionHelpers.<Map<?, ?>>getStaticField(CoverWindow.class, "LIVE").clear();
        ReflectionHelpers.<java.util.Set<?>>getStaticField(CoverWindow.class, "VISIBLE").clear();
        ReflectionHelpers.setStaticField(CoverActivity.class, "sText", null);
        ReflectionHelpers.setStaticField(NoticeActivity.class, "sShown", null);
        ReflectionHelpers.setStaticField(Watch.class, "sWatch", null);
        ReflectionHelpers.setStaticField(ForeignBlank.class, "sStarted", false);
        open(TheApp.class);
    }

    /** The test is over: no thread of the app goes on in the next one. */
    void over() {
        Clock.stage = null;
        for (Thread t : threads()) t.interrupt();
    }

    /** The threads of the app without a looper. */
    private static List<Thread> threads() {
        List<Thread> out = new ArrayList<>();
        for (Thread t : Thread.getAllStackTraces().keySet()) if (t.getName().startsWith("lumen-") && !(t instanceof HandlerThread)) out.add(t);
        return out;
    }

    private synchronized void sleeps(long until) {
        asleep.put(Thread.currentThread(), until);
        try {
            while (SystemClock.elapsedRealtime() < until) wait();
        } catch (InterruptedException e) {
            throw new IllegalStateException("the test is over", e);
        } finally {
            asleep.remove(Thread.currentThread());
        }
    }

    /** Every thread of the app has done what is due: it sleeps on, or waits for somebody to call it. */
    private void everyThread() {
        synchronized (this) { notifyAll(); }
        do {
            Watch watch = ReflectionHelpers.getStaticField(Watch.class, "sWatch");
            // a thread that an executor has just called still looks as if it waited, so it gets a task of ours after the ones of the app
            Future<?> last = watch == null ? null : ReflectionHelpers.<ExecutorService>getField(watch, "hal").submit(() -> { });
            for (Thread t : threads()) {
                for (long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(HANGS_S); !rests(t, last); pause()) {
                    if (System.nanoTime() > end) throw new AssertionError(t.getName() + " hangs at " + Arrays.toString(t.getStackTrace()));
                }
            }
        } while (AppProcess.settle());
    }

    private synchronized boolean rests(Thread t, Future<?> last) {
        Long until = asleep.get(t);
        if (until != null) return until > SystemClock.elapsedRealtime();
        if (t.getName().equals(HAL)) return last == null || last.isDone() || asleep.keySet().stream().anyMatch(s -> s.getName().equals(HAL));
        return t.getState() == Thread.State.WAITING || t.getState() == Thread.State.TIMED_WAITING || !t.isAlive();
    }

    /** The user or another app opens {@code c}. */
    void open(Class<? extends Activity> c) {
        start(new Intent(app, c));
        settle();
    }

    /** {@code ms} pass for everybody. */
    void run(long ms) {
        for (long t = 0; t < ms; t += 50) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(50));
            work();
        }
    }

    /** The projector is left alone for so long: the clock goes on, and what looks every second looks once. */
    void later(long ms) {
        ShadowSystemClock.advanceBy(Duration.ofMillis(ms));
        run(3_000);
    }

    /** Runs until {@code true}, at most {@code ms}. */
    boolean until(java.util.function.BooleanSupplier done, long ms) {
        for (long t = 0; t < ms && !done.getAsBoolean(); t += 50) run(50);
        return done.getAsBoolean();
    }

    private static void pause() {
        try {
            Thread.sleep(1);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** The threads of the app, then Android's part. */
    void work() {
        everyThread();
        for (Intent i; !busy && (i = shadowOf(app).getNextStartedActivity()) != null; starts++) start(i);
        settle();
        shadowOf(Looper.getMainLooper()).idle();
    }

    private void start(Intent i) {
        Class<? extends Activity> c;
        try {
            c = Class.forName(i.getComponent().getClassName()).asSubclass(Activity.class);
        } catch (ClassNotFoundException e) {
            throw new AssertionError(e);
        }
        Entry there = null;
        for (Entry e : stack) if (c.isInstance(e.control.get()) && !e.control.get().isFinishing()) there = e;
        if (there == null) {
            there = new Entry(Robolectric.buildActivity(c, i), !translucent(c));
            stack.add(there);
            there.control.create();
        } else {
            stack.remove(there);                                            // singleTask: the one that is there comes to the front
            stack.add(there);
            there.control.newIntent(i);
        }
    }

    /** Every window gets the state that its place gives it. */
    private void settle() {
        stack.sort((a, b) -> Boolean.compare(b.control.get().isFinishing(), a.control.get().isFinishing()));
        while (stack.get(0).control.get().isFinishing()) {
            Entry e = stack.remove(0);
            if (e.resumed) e.control.pause();
            if (e.started) e.control.stop();
            e.control.destroy();
        }
        int bottom = stack.size() - 1;
        while (bottom > 0 && !stack.get(bottom).opaque) bottom--;
        Entry top = stack.get(stack.size() - 1);
        for (Entry e : stack) {
            if (e != top && e.resumed) {
                e.control.pause();
                e.resumed = false;
            }
        }
        for (int n = stack.size() - 1; n >= bottom; n--) {
            Entry e = stack.get(n);
            if (!e.started) e.control.start();
            e.started = true;
            if (e == top && !e.resumed) {
                e.control.resume().visible();
                e.resumed = true;
            }
        }
        for (int n = 0; n < bottom; n++) {
            Entry e = stack.get(n);
            if (e.started) e.control.stop();
            e.started = false;
        }
        for (Entry e : stack) if (e.control.get().isFinishing()) { settle(); return; }
    }

    /** The window in front. */
    Activity front() {
        return stack.get(stack.size() - 1).control.get();
    }

    /** Whether {@code c} has a window at all, on screen or not. */
    boolean has(Class<? extends Activity> c) {
        return stack.stream().anyMatch(e -> c.isInstance(e.control.get()));
    }

    /** Android has not stopped what the user watches: an HDMI input keeps its signal, a player its place. */
    boolean theAppRuns() {
        return stack.stream().anyMatch(e -> e.control.get() instanceof TheApp && e.started);
    }

    /** What the window in front says under its title, null: nothing. */
    String words() {
        List<String> all = new ArrayList<>();
        collect(front().findViewById(android.R.id.content), all);
        return all.size() < 2 ? null : all.get(1);
    }

    private static void collect(View v, List<String> out) {
        if (v instanceof TextView) out.add(((TextView) v).getText().toString());
        for (int i = 0; v instanceof ViewGroup && i < ((ViewGroup) v).getChildCount(); i++) collect(((ViewGroup) v).getChildAt(i), out);
    }

    /** What the theme of the activity in the app's manifest says: Android keeps the app below a translucent one running. */
    static boolean translucent(Class<? extends Activity> c) {
        if (c == TheApp.class || c == Home.class) return false;
        try {
            NodeList all = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                    .parse(new File(System.getProperty("eyeguard.manifest"))).getElementsByTagName("activity");
            for (int i = 0; i < all.getLength(); i++) {
                Element e = (Element) all.item(i);
                if (!e.getAttribute("android:name").equals("." + c.getSimpleName())) continue;
                String theme = e.getAttribute("android:theme").replace("@android:style/", "").replace('.', '_');
                Resources.Theme t = Resources.getSystem().newTheme();
                t.applyStyle(android.R.style.class.getField(theme).getInt(null), true);
                try (TypedArray a = t.obtainStyledAttributes(new int[] {android.R.attr.windowIsTranslucent, android.R.attr.windowIsFloating})) {
                    return a.getBoolean(0, false) || a.getBoolean(1, false);
                }
            }
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        throw new AssertionError(c + " is not in the manifest");
    }
}
