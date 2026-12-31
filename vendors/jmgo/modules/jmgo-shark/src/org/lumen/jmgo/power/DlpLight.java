// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.power;

import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.jmgo.shark.SharkHidl;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * The Android side of {@link DlpPower} in a Lumen app, on one worker thread (the HAL refuses the main thread).
 *
 * <p>The display goes off: the light too, under a partial wake lock until the vendor has answered, so that it is off before the kernel suspends. From
 * then on until the light of the next wake is due a look every {@link #TICK_MS} keeps the lasers off, because each resume of the kernel lights them,
 * also one that wakes nobody. It holds no wake lock and does not wake the kernel: a sleeping one does not count its time.
 *
 * <p>The display comes on: {@link DlpPower#WAKE_DELAY_MS} later the light engine starts in the dark, then come the actuator and the light, and both are
 * read. A display that went off again drops what is left of it. A wake that the kernel does not know is sent back to sleep, as by the stock.
 * A light engine that does not come up gets its light once all the same, and stays dark after that: its lasers without it are a white wall.
 *
 * <p>Its worker is the one thread of the app that calls the HAL ({@link #thread}): the rows of the menu run on it too, one after the other
 * with the light of a sleep.
 */
public final class DlpLight {
    static final String TAG = "LumenJmgoLight";
    /** The longest the light of a chip that starts is waited for; then it is switched on all the same, once. */
    static final long READY_MS = 15_000L;
    private static final long READY_LOOK_MS = 200L;
    /** The longest the sleep calls may hold the suspend: three tries of two calls, behind a start of the chip that still runs. */
    static final long HOLD_MS = READY_MS + 5_000L;
    /** While the lasers have to stay off: how often it is looked whether the kernel has stopped. */
    static final long TICK_MS = 50L;
    /** A look that comes so late was stopped: by a suspend, or by one that the kernel gave up, which lights the lasers too and leaves no gap in uptime. */
    static final long STOPPED_MS = 200L;
    /** So long the lasers are read after a stop. On a KD21CN they were lit at the resume, and once more 0.6 to 1 s later. */
    static final long GUARD_MS = 2_000L;
    /** Without a stop they are read so often: one that was too short to be seen lights them too, and nobody knows yet what lights them the second time. */
    static final long LASERS_MS = 1_000L;
    /**
     * Ours, not the stock's: a kernel that is awake so long after a sleep or after a stop takes keys again. Something keeps it awake then (on a KD21CN
     * Android's HDMI service did for over a minute), and without its keys nobody could wake the projector.
     */
    static final long KEYS_MS = 10_000L;
    /** JmgoPowerManager.checkWakeUpFlagStatus: back to sleep 100 ms after a wake that is none */
    static final long BACK_MS = 100L;
    /** An Android that is still awake so long after that is awake. */
    static final long BACK_CHECK_MS = 2_000L;
    /** A vendor that did not take the light is asked again a second later, this often: a projector that is awake and dark helps nobody. */
    static final int LIGHT_TRIES = 60;
    /** A light that the vendor took and that does not read on is sent again so often. */
    static final int HALF_TRIES = 10;
    private static DlpLight sInstance;

    private final DlpPower power;
    private final Handler worker;
    /** {@link #hold} covers the calls of a sleep, {@link #guard} the lasers after a stop of the kernel. */
    private final PowerManager.WakeLock hold, guard;
    private final Runnable light = this::nextOfWake, again = this::again, look = this::look, tick = this::tick, back = this::back, stayed = this::stayed;

    // the worker thread has all of these
    /** the tries that {@link #again} has left, and those for a light that was taken by halves */
    private int left, halves;
    /** who waits for the light of {@link #turnOn}, null = nobody */
    private Runnable lit;
    /** the display is surely on, given with the last wake */
    private BooleanSupplier on;
    /** Android's way back to sleep, given with the last wake */
    private Runnable sleepAgain;
    /** a wake whose light is still to come, and whether its light engine has been started */
    private boolean pending, started;
    /** uptime until which the light engine may take to be ready, 0 = it has not been asked to start yet, the largest = it had its light without that */
    private long readyUntil;
    /** the lasers are kept off */
    private boolean watching;
    /** elapsed time of the last look */
    private long looked;
    /** uptime until which the lasers are read at each look, and at which the keys come back, 0 = neither; and at which the lasers are read in any case */
    private long guardUntil, keysAt, lasersAt;

    private DlpLight(Context app) { this(app, new DlpPower(new SharkHidl(), new FlagNode(), m -> Log.i(TAG, m))); }

    DlpLight(Context app, DlpPower power) {
        HandlerThread t = new HandlerThread("jmgo-light");
        t.start();
        worker = new Handler(t.getLooper());
        this.power = power;
        PowerManager pm = app.getSystemService(PowerManager.class);
        hold = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, TAG);
        hold.setReferenceCounted(false);
        guard = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, TAG + "Guard");
        guard.setReferenceCounted(false);
    }

    /** {@link DlpPower#end}, then {@code then}, on the worker thread. */
    public void end(Runnable then) {
        worker.post(() -> {
            power.end();
            then.run();
        });
    }

    public static synchronized DlpLight get(Context c) {
        if (sInstance == null) sInstance = new DlpLight(c.getApplicationContext());
        return sInstance;
    }

    /**
     * Process start: what the process before it has left undone. A display that is off ({@code off}) makes its sleep this one's. Beside a display that is
     * on a light that is off is lit, if the kernel has slept in this boot: before that nobody but the user turns it off ({@code dark}, "Turn off screen").
     */
    public void onStart(boolean off, BooleanSupplier displayOn, Runnable sleepAgain, boolean dark) {
        post("start", () -> {
            on = displayOn;
            this.sleepAgain = sleepAgain;
            if (off) {
                power.adopt();
                keysAt = SystemClock.uptimeMillis() + KEYS_MS;
                watch();
                return;
            }
            power.keysBack();
            if (slept() >= STOPPED_MS && !dark && !power.shines()) {
                power.keepLasersOff();
                watch();
                waken();
            }
        });
    }

    /** SCREEN_OFF (main thread): the stock light off sequence, the suspend held until it is done. {@code displayOn}: Android may be awake again by now. */
    public void onScreenOff(BooleanSupplier displayOn) {
        hold.acquire(HOLD_MS);
        post("screen off", () -> {
            try {
                boolean over = displayOn.getAsBoolean();
                for (Runnable r : new Runnable[] {again, look, back, stayed}) worker.removeCallbacks(r);
                if (power.sleep(!over) && !over) keysAt = SystemClock.uptimeMillis() + KEYS_MS;
                noWake();
                // a key that was through before the flag: Android wakes by it now
                if (!over && displayOn.getAsBoolean()) power.keysBack();
                watch();
            } finally {
                hold.release();
            }
        });
    }

    /** SCREEN_ON (main thread): the light back after the stock delay, while {@code displayOn}; {@code sleepAgain} puts Android back to sleep. */
    public void onScreenOn(BooleanSupplier displayOn, Runnable sleepAgain) {
        post("screen on", () -> {
            on = displayOn;
            this.sleepAgain = sleepAgain;
            if (power.realWake()) {
                if (power.wake()) waken();
                return;
            }
            Log.i(TAG, "a wake without a sleep of the kernel: back to sleep");
            worker.postDelayed(back, BACK_MS);
        });
    }

    private void back() {
        if (!on.getAsBoolean()) return;                         // its SCREEN_OFF is on the way
        sleepAgain.run();
        worker.postDelayed(stayed, BACK_CHECK_MS);
    }

    /** Android did not go back to sleep: then it is awake, with its keys and its light. */
    private void stayed() {
        if (!on.getAsBoolean()) return;
        power.keysBack();
        if (power.wake()) waken();
    }

    private void waken() {
        pending = true;
        started = false;
        readyUntil = 0;
        worker.removeCallbacks(light);
        worker.postDelayed(light, DlpPower.WAKE_DELAY_MS);
    }

    private void noWake() {
        pending = false;
        worker.removeCallbacks(light);
    }

    /**
     * The next step of a wake. Each is a message of its own, so that a SCREEN_OFF that came while the light engine started stops the rest. A display
     * that went off again, or that cannot be read, gets no light: asked again until it is on or SCREEN_OFF ends the wait.
     */
    private void nextOfWake() {
        if (!on.getAsBoolean()) {
            worker.postDelayed(light, DlpPower.WAKE_DELAY_MS);
            return;
        }
        long up = SystemClock.uptimeMillis();
        if (readyUntil == 0) readyUntil = up + READY_MS;
        boolean ready = started && power.ready();
        if (ready || up >= readyUntil) {
            noWake();
            unwatch();
            newTries(ready ? up + READY_MS : up);
            if (ready) sent(power.lightOn());
            else again();
        } else if (started) {
            worker.postDelayed(light, READY_LOOK_MS);
        } else {
            started = power.start();
            worker.postDelayed(light, started ? 0 : DlpPower.WAKE_DELAY_MS);
        }
    }

    private void newTries(long readyUntil) {
        left = LIGHT_TRIES;
        halves = HALF_TRIES;
        this.readyUntil = readyUntil;
    }

    /** Until light and lasers read on, or the next word about the light. */
    private void again() {
        boolean anyway = SystemClock.uptimeMillis() >= readyUntil;
        if (anyway) readyUntil = Long.MAX_VALUE;
        sent(power.relight(anyway));
    }

    private void sent(DlpPower.Light now) {
        if (now == DlpPower.Light.ON) {
            Runnable heard = lit;
            lit = null;
            if (heard != null) heard.run();
            worker.postDelayed(look, DlpPower.WAKE_DELAY_MS);
        } else if (--left > 0 && (now == DlpPower.Light.REFUSED || --halves > 0)) {
            worker.postDelayed(again, DlpPower.WAKE_DELAY_MS);
        } else {
            Log.w(TAG, "no light: given up until the next word about it");
        }
    }

    /** Once more a second later: a call that the process before this one had sent may have ended behind ours. */
    private void look() { if (!watching && --left > 0 && !power.shines()) again(); }

    /** From now on no resume of the kernel leaves the lasers on. */
    private void watch() {
        if (watching) return;
        watching = true;
        lasersAt = SystemClock.uptimeMillis() + LASERS_MS;
        lookAgain();
    }

    private void lookAgain() {
        looked = SystemClock.elapsedRealtime();
        worker.postDelayed(tick, TICK_MS);
    }

    /** How long the kernel has slept in this boot: uptime does not count it. */
    private static long slept() { return SystemClock.elapsedRealtime() - SystemClock.uptimeMillis(); }

    private void unwatch() {
        watching = false;
        guardUntil = keysAt = 0;
        worker.removeCallbacks(tick);
        guard.release();
    }

    private void tick() {
        long up = SystemClock.uptimeMillis();
        if (SystemClock.elapsedRealtime() - looked >= STOPPED_MS) {
            power.lasersOff();
            guard.acquire(GUARD_MS + STOPPED_MS);
            guardUntil = up + GUARD_MS;
            // after a sleep of the kernel too: on a KD21CN the flag read 0 behind one that the clock had ended
            keysAt = up + KEYS_MS;
        } else if (guardUntil != 0 || up >= lasersAt) {
            power.keepLasersOff();
            lasersAt = up + LASERS_MS;
        }
        if (guardUntil != 0 && up >= guardUntil) {
            guardUntil = 0;
            guard.release();
        }
        if (keysAt != 0 && up >= keysAt) {
            keysAt = 0;
            power.keysBack();
        }
        lookAgain();
    }

    /** The thread of every call to the HAL. */
    public Executor thread() { return worker::post; }

    /**
     * "Turn off screen" ({@link DlpPower#dark}); {@code done} on the worker thread: the light reads off. A wake that has no light yet stays without one.
     * A light that did not go off has to be there a second later.
     */
    public void turnOff(Consumer<Boolean> done) {
        worker.post(() -> {
            boolean off = power.dark();
            worker.removeCallbacks(again);
            worker.removeCallbacks(look);
            if (off) {
                lit = null;
                if (pending) {
                    noWake();
                    unwatch();
                }
            } else if (!pending) {
                newTries(SystemClock.uptimeMillis() + READY_MS);
                worker.postDelayed(look, DlpPower.WAKE_DELAY_MS);
            }
            done.accept(off);
        });
    }

    /** Its end ({@link DlpPower#relight}); {@code lit} on the worker thread once the light reads on. A wake that is under way brings it by itself. */
    public void turnOn(Runnable lit) {
        worker.post(() -> {
            this.lit = lit;
            if (pending) return;
            worker.removeCallbacks(again);
            worker.removeCallbacks(look);
            newTries(SystemClock.uptimeMillis() + READY_MS);
            again();
        });
    }

    /** One read of light and lasers, the answer on the worker thread; a failed one counts as not on. */
    public void read(Consumer<Boolean> on) { worker.post(() -> on.accept(power.shines())); }

    private void post(String what, Runnable r) {
        worker.post(() -> {
            try {
                r.run();
            } catch (Throwable t) {
                Log.w(TAG, what + ": " + t);
            }
        });
    }

    /** The kernel flag node as stock's system_server uses it (a failed write or read is logged, nothing else). */
    private static final class FlagNode implements DlpPower.Flag {
        @Override public void write(String value) {
            try (FileWriter w = new FileWriter(DlpPower.WAKEUP_FLAG)) {
                w.write(value);
            } catch (Throwable t) {
                Log.w(TAG, DlpPower.WAKEUP_FLAG + " not written: " + t);
            }
        }

        @Override public String read() {
            try (BufferedReader r = new BufferedReader(new FileReader(DlpPower.WAKEUP_FLAG))) {
                String line = r.readLine();
                return line == null ? null : line.trim();
            } catch (Throwable t) {
                Log.w(TAG, DlpPower.WAKEUP_FLAG + " not read: " + t);
                return null;
            }
        }
    }
}
