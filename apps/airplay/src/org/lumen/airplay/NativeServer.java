/*
 * The native UxPlay server and its handle: made, started, asked and stopped on the "airplay-ctl" thread, because
 * those calls may block. The handle is guarded by a lock: whoever calls into the server takes the read lock, swapping the
 * handle takes the write lock.
 * Taken out of AirPlayService, which is ported to Java from jqssun/android-airplay-server v0.0.31
 * service/AirPlayService.kt (GPL-3.0).
 *
 * Copyright (C) jqssun / android-airplay-server contributors
 * Copyright (C) 2026 Z9X project
 * SPDX-License-Identifier: GPL-3.0-only
 */
package org.lumen.airplay;

import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import android.view.Surface;

import java.io.File;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Consumer;

final class NativeServer {
    private static final String TAG = AirPlayService.TAG;
    private static final int FIRST_PORT = 7000, LAST_PORT = 7010;
    private static final int FPS = 60;

    /** A server that runs, and what the network has to know of it. */
    static final class Up {
        final int port;
        final String raopName;
        final String[] raopTxt, airplayTxt;

        private Up(long h, int port) {
            this.port = port;
            raopTxt = NativeBridge.txt(h, NativeBridge.SERVICE_RAOP);
            airplayTxt = NativeBridge.txt(h, NativeBridge.SERVICE_AIRPLAY);
            raopName = NativeBridge.raopServiceName(h);
        }
    }

    private final Handler main;
    private final HandlerThread thread = new HandlerThread("airplay-ctl");
    private final Handler ctl;
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
    private volatile long handle;           // written under the write lock

    NativeServer(Handler main) {
        this.main = main;
        thread.start();
        ctl = new Handler(thread.getLooper());
    }

    /** Off the main thread, in the order of the calls to the server. */
    void post(Runnable r) { ctl.post(r); }

    /** The thread ends after everything that was asked of it. */
    void quit() { ctl.post(thread::quitSafely); }

    /** The running server, 0 = none. */
    long handle() { return handle; }

    // ------------------------------------------------------------------ start and stop

    /** Exactly one of the two is told, on the main thread: a failure never ends in silence. */
    void start(Context c, Prefs.Config config, NativeBridge.Callback cb, Consumer<Up> up, Consumer<String> failed) {
        ctl.post(() -> {
            long h = 0;
            boolean started = false;
            try {
                if (!NativeBridge.load()) {
                    main.post(() -> failed.accept("native library not loaded"));
                    return;
                }
                int width = config.hevc4k ? 3840 : 1920, height = config.hevc4k ? 2160 : 1080;
                String key = new File(c.getFilesDir(), "airplay.pem").getAbsolutePath();
                h = NativeBridge.create(cb, Prefs.deviceId(c), config.name, key, config.pinMode, config.fixedPin, config.nohold,
                        config.hevc4k, config.videoUrl, width, height, FPS, config.latencyMs);
                if (h == 0) {
                    main.post(() -> failed.accept("NativeBridge.create failed"));
                    return;
                }
                int port = -1;
                for (int p = FIRST_PORT; p <= LAST_PORT && port <= 0; p++) port = NativeBridge.start(h, p);
                if (port <= 0) {
                    long dead = h;
                    h = 0;
                    NativeBridge.destroy(dead);
                    main.post(() -> failed.accept("no free port in " + FIRST_PORT + ".." + LAST_PORT));
                    return;
                }
                started = true;
                Up server = new Up(h, port);
                swap(h);
                h = 0;   // owned by the handle now (stop releases it)
                main.post(() -> up.accept(server));
            } catch (Throwable t) {
                Log.e(TAG, "native start", t);
                if (h != 0) {
                    try {
                        if (started) NativeBridge.stop(h);
                        NativeBridge.destroy(h);
                    } catch (Throwable t2) {
                        Log.w(TAG, "native cleanup: " + t2);
                    }
                }
                String why = String.valueOf(t);
                main.post(() -> failed.accept(why));
            }
        });
    }

    /** Stops and destroys the current server, if any; {@code gone} is told its handle, on the main thread. */
    void stop(Consumer<Long> gone) {
        ctl.post(() -> {
            long h = swap(0);   // waits for the calls in flight
            if (h == 0) return;
            NativeBridge.stop(h);
            NativeBridge.destroy(h);   // releases the display surface it held
            main.post(() -> gone.accept(h));
        });
    }

    private long swap(long h) {
        lock.writeLock().lock();
        try {
            long was = handle;
            handle = h;
            return was;
        } finally {
            lock.writeLock().unlock();
        }
    }

    // ------------------------------------------------------------------ calls into the running one

    /** The server that has the surface now, 0 = none. */
    long setSurface(Surface s) {
        lock.readLock().lock();
        try {
            if (handle != 0) NativeBridge.setSurface(handle, s);
            return s != null ? handle : 0;
        } finally {
            lock.readLock().unlock();
        }
    }

    void mute(boolean on) {
        lock.readLock().lock();
        try {
            if (handle != 0) NativeBridge.setOutputMuted(handle, on);
        } finally {
            lock.readLock().unlock();
        }
    }

    void playbackInfo(float pos, float dur, float rate, boolean ready) {
        if (!lock.readLock().tryLock()) return;   // never block the UI on a restart
        try {
            if (handle != 0) NativeBridge.updatePlaybackInfo(handle, pos, dur, rate, ready);
        } finally {
            lock.readLock().unlock();
        }
    }

    void disconnectAll() {
        ctl.post(() -> {
            lock.readLock().lock();
            try {
                if (handle != 0) NativeBridge.disconnectAll(handle);
            } finally {
                lock.readLock().unlock();
            }
        });
    }

    /** {@code dead} runs on the main thread when the RTSP/HTTP thread of the server has ended. */
    void check(Runnable dead) {
        ctl.post(() -> {
            boolean alive;
            lock.readLock().lock();
            try {
                alive = handle == 0 || NativeBridge.isRunning(handle);
            } finally {
                lock.readLock().unlock();
            }
            if (!alive) main.post(dead);
        });
    }
}
