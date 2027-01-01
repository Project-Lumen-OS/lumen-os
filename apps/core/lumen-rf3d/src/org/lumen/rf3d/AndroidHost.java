// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemProperties;
import android.provider.Settings;
import android.util.Log;
import android.view.Choreographer;
import android.view.SurfaceControl;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.function.LongConsumer;
import java.util.function.Supplier;

/** The projector around the engine: init, Android's Bluetooth, the screen. Nothing is asked before somebody wants the glasses. */
final class AndroidHost implements Host {
    private static final String MARK = "sys.lumen.rf3d";
    /** Where a vendor has the files of its services. */
    private static final String[] INIT = {"/vendor/etc/init", "/vendor/etc/init/hw", "/odm/etc/init"};
    private static final long OFF_MS = 10_000, ON_MS = 20_000;

    private final Context app;

    /** Makes an empty layer above the screen, for {@link Point}. */
    private final Supplier<SurfaceControl> layer;

    AndroidHost(Context app, Supplier<SurfaceControl> layer) {
        this.app = app;
        this.layer = layer;
    }

    // ------------------------------------------------------------------ init

    @Override public Link link() throws Exception { return AidlLink.find(); }

    @Override public String service() {
        List<String> files = new ArrayList<>();
        for (String folder : INIT) {
            File[] rc = new File(folder).listFiles(f -> f.isFile() && f.getName().endsWith(".rc"));
            if (rc != null) for (File f : rc) {
                try {
                    files.add(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
                } catch (IOException | RuntimeException e) {
                    Log.w(Link.TAG, f + ": " + e);
                }
            }
        }
        return InitServices.bluetooth(files, key -> SystemProperties.get(key, ""));
    }

    @Override public int process(String service) { return SystemProperties.getInt("init.svc_debug_pid." + service, 0); }

    @Override public void restart(String service) { SystemProperties.set("ctl.restart", service); }

    @Override public String mark() { return SystemProperties.get(MARK, ""); }

    @Override public boolean mark(String service) {
        try {
            SystemProperties.set(MARK, service);
        } catch (RuntimeException e) {
            Log.w(Link.TAG, "the mark: " + e);
        }
        return mark().equals(service);
    }

    // ------------------------------------------------------------------ Android's Bluetooth

    private BluetoothAdapter bluetooth() {
        BluetoothManager m = app.getSystemService(BluetoothManager.class);
        return m == null ? null : m.getAdapter();
    }

    private static int state(BluetoothAdapter b) { return b == null ? BluetoothAdapter.STATE_OFF : b.getState(); }

    /** 2 is a Bluetooth that comes back with the end of airplane mode, and nobody wants it before. */
    private boolean setting() { return Settings.Global.getInt(app.getContentResolver(), Settings.Global.BLUETOOTH_ON, 0) == 1; }

    @Override public boolean bluetoothOn() { return state(bluetooth()) == BluetoothAdapter.STATE_ON; }

    @Override public boolean bluetoothWanted() { return setting() || bluetoothOn(); }

    @Override public boolean restartBluetooth() throws InterruptedException {
        BluetoothAdapter b = bluetooth();
        if (b == null) return false;
        boolean set = setting();
        try {
            b.disable(false);                                    // the setting stays: a power cut in between must not leave the projector without its remote
            reaches(b, BluetoothAdapter.STATE_OFF, OFF_MS);
            Thread.sleep(1_000);
        } finally {
            if (!set || setting()) b.enable();                   // unless the user has switched it off meanwhile
        }
        if (reaches(b, BluetoothAdapter.STATE_ON, ON_MS)) return true;
        if (set && !setting()) return false;
        b.enable();
        return reaches(b, BluetoothAdapter.STATE_ON, ON_MS);
    }

    private static boolean reaches(BluetoothAdapter b, int state, long ms) throws InterruptedException {
        for (long end = System.nanoTime() + ms * 1_000_000; System.nanoTime() < end; Thread.sleep(100)) if (state(b) == state) return true;
        return state(b) == state;
    }

    // ------------------------------------------------------------------ sleep

    private PowerManager power() { return app.getSystemService(PowerManager.class); }

    @Override public boolean awake() { return power().isInteractive(); }

    @Override public Work stayUp(long ms) {
        PowerManager.WakeLock lock = power().newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lumen:rf3d");
        lock.setReferenceCounted(false);                         // it may have let go by itself
        lock.acquire(ms);
        return lock::release;
    }

    // ------------------------------------------------------------------ threads and time

    @Override public Work beat(LongConsumer vsync) {
        HandlerThread t = new HandlerThread("rf3d-beat", Process.THREAD_PRIORITY_URGENT_DISPLAY);
        t.start();
        Beats beats = new Beats(layer, vsync);
        Handler h = new Handler(t.getLooper());
        h.post(beats);
        return () -> {
            h.post(beats::close);
            t.quitSafely();
        };
    }

    /** Hears each vsync of Android, and keeps them those of the screen with its {@link Point}. All of it on one thread. */
    private static final class Beats implements Runnable, Choreographer.FrameCallback {
        private final Supplier<SurfaceControl> layer;
        private final LongConsumer vsync;
        private Point point;
        private boolean ends;

        Beats(Supplier<SurfaceControl> layer, LongConsumer vsync) {
            this.layer = layer;
            this.vsync = vsync;
        }

        @Override public void run() {
            point = Point.on(layer);
            Choreographer.getInstance().postFrameCallback(this);
        }

        @Override public void doFrame(long ns) {
            if (ends) return;
            vsync.accept(ns);
            Choreographer.getInstance().postFrameCallback(this);
            if (point == null) return;
            try {
                point.draw();
            } catch (RuntimeException e) {                       // the display has gone: without it until the next start
                Log.w(Link.TAG, "the point on the screen: " + e);
                point.close();
                point = null;
            }
        }

        void close() {
            ends = true;
            if (point != null) point.close();
            point = null;
        }
    }

    @Override public Work every(String thread, long ms, Runnable step) {
        Steps s = new Steps(thread, ms, step);
        s.start();
        return s;
    }

    private static final class Steps extends Thread implements Work {
        private final long ms;
        private final Runnable step;
        private volatile boolean ends;

        Steps(String name, long ms, Runnable step) {
            super(name);
            this.ms = ms;
            this.step = step;
        }

        @Override public void run() {
            try {
                while (!ends) {
                    step.run();
                    Thread.sleep(ms);
                }
            } catch (InterruptedException ended) {
                // close() is in a hurry
            }
        }

        /** Waits for the step that is on its way. */
        @Override public void close() {
            ends = true;
            interrupt();
            try {
                join(1_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Override public void run(String thread, Runnable life) { new Thread(life, thread).start(); }

    @Override public long now() { return System.nanoTime(); }

    @Override public void sleep(long ms) throws InterruptedException { Thread.sleep(ms); }
}
