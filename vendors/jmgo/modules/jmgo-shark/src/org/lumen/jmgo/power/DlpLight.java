// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.power;

import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.PowerManager;
import android.util.Log;

import org.lumen.jmgo.shark.SharkHidl;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * The Android side of {@link DlpPower} in a Lumen app: the light off when the screen goes off, back on
 * {@link DlpPower#WAKE_DELAY_MS} after it comes on, on one worker thread (the HAL refuses the main thread). The
 * screen off holds a partial wake lock until the vendor answered, so the light is off before the kernel suspends.
 * Lumen's framework has no JMGO step that sends Android back to sleep, so every wake lights (no real wake check).
 * A screen off before the delayed light ran drops it: nothing came back on, nothing is sent.
 *
 * <p>Its worker is the one thread of the app that calls the HAL ({@link #thread}): the rows of the menu run on it too, one after the other
 * with the light of a sleep.
 */
public final class DlpLight {
    static final String TAG = "LumenJmgoLight";
    /** the longest the sleep calls may hold the suspend (three tries of two calls) */
    static final long HOLD_MS = 5_000L;
    /** A vendor that did not take the light is asked again a second later, this often: a projector that is awake and dark helps nobody. */
    static final int LIGHT_TRIES = 60;
    private static DlpLight sInstance;

    private final DlpPower power;
    private final Handler worker;
    private final PowerManager.WakeLock hold;
    private final Runnable light, again;
    /** the tries that {@link #again} has left (worker thread) */
    private int left;
    /** who waits for the light of {@link #turnOn} (worker thread), null = nobody */
    private Runnable lit;
    /** the display is surely on (worker thread), given with the last wake */
    private BooleanSupplier on;
    /** a LIGHT wake whose delayed light has not run yet (worker thread) */
    private boolean pending;

    private DlpLight(Context app) { this(app, new DlpPower(new SharkHidl(), new KernelFlag(), m -> Log.i(TAG, m), false)); }

    DlpLight(Context app, DlpPower power) {
        HandlerThread t = new HandlerThread("jmgo-light");
        t.start();
        worker = new Handler(t.getLooper());
        this.power = power;
        hold = app.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, TAG);
        hold.setReferenceCounted(false);
        light = this::lightOn;
        again = this::again;
    }

    public static synchronized DlpLight get(Context c) {
        if (sInstance == null) sInstance = new DlpLight(c.getApplicationContext());
        return sInstance;
    }

    /** SCREEN_OFF (main thread): the stock light off sequence, the suspend held until it is done. */
    public void onScreenOff() {
        hold.acquire(HOLD_MS);
        worker.post(() -> {
            worker.removeCallbacks(again);
            try {
                if (pending) {
                    worker.removeCallbacks(light);
                    pending = false;
                    power.wakeAborted();
                } else {
                    power.sleep();
                }
            } catch (Throwable t) {
                Log.w(TAG, "screen off: " + t);
            } finally {
                hold.release();
            }
        });
    }

    /** The delayed light of a wake. A display that went off again, or that cannot be read, gets none: asked again until it is on or SCREEN_OFF ends the wait. */
    private void lightOn() {
        if (!on.getAsBoolean()) {
            worker.postDelayed(light, DlpPower.WAKE_DELAY_MS);
            return;
        }
        pending = false;
        left = LIGHT_TRIES;
        if (!power.lightOn()) worker.postDelayed(again, DlpPower.WAKE_DELAY_MS);
    }

    /** Until the vendor has taken it, or the next word about the light. */
    private void again() {
        if (power.relight()) {
            Runnable heard = lit;
            lit = null;
            if (heard != null) heard.run();
        } else if (--left > 0) {
            worker.postDelayed(again, DlpPower.WAKE_DELAY_MS);
        }
    }

    /** SCREEN_ON (main thread): the light back after the stock delay, while {@code displayOn}. */
    public void onScreenOn(BooleanSupplier displayOn) {
        worker.post(() -> {
            on = displayOn;
            try {
                if (power.wake() == DlpWake.LIGHT) {
                    pending = true;
                    worker.postDelayed(light, DlpPower.WAKE_DELAY_MS);
                }
            } catch (Throwable t) {
                Log.w(TAG, "screen on: " + t);
            }
        });
    }

    /** The thread of every call to the HAL. */
    public Executor thread() { return worker::post; }

    /** "Turn off screen" ({@link DlpPower#dark}); {@code done} on the worker thread: the light reads off. */
    public void turnOff(Consumer<Boolean> done) {
        worker.post(() -> {
            worker.removeCallbacks(again);
            lit = null;
            done.accept(power.dark());
        });
    }

    /** Its end ({@link DlpPower#relight}); {@code lit} on the worker thread once the vendor has taken it. */
    public void turnOn(Runnable lit) {
        worker.post(() -> {
            worker.removeCallbacks(again);
            this.lit = lit;
            left = LIGHT_TRIES;
            again();
        });
    }

    /** One read of the light, the answer on the worker thread; a failed one counts as not on. */
    public void read(Consumer<Boolean> on) { worker.post(() -> on.accept(Boolean.TRUE.equals(power.lit()))); }

    /** The kernel flag node as stock's system_server writes it (a failed write or read is logged, nothing else). */
    static final class KernelFlag implements DlpPower.Flag {
        @Override
        public void write(String value) {
            try (FileWriter w = new FileWriter(DlpPower.WAKEUP_FLAG)) {
                w.write(value);
            } catch (Throwable t) {
                Log.w(TAG, DlpPower.WAKEUP_FLAG + " not written: " + t);
            }
        }

        @Override
        public String read() {
            try (BufferedReader r = new BufferedReader(new FileReader(DlpPower.WAKEUP_FLAG))) {
                String s = r.readLine();
                return s == null ? null : s.trim();
            } catch (Throwable t) {
                return null;
            }
        }
    }
}
