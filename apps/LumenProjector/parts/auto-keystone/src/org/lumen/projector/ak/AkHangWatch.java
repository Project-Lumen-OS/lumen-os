// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ak;

import android.os.Debug;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.projector.SafeHandler;
import org.lumen.projector.Ui;

/**
 * Watches the main thread while a window that eats every key covers the picture: a thread that does not answer for {@value #HANG_MS} ms
 * would leave the user before a black screen, so its stack goes to the log and the process ends. The system starts it again at once,
 * and the window is gone. Between the steps the main thread is idle and answers in milliseconds. Uptime clock (stops in suspend).
 */
final class AkHangWatch {
    private static final String TAG = AkScreen.TAG;
    /** Ping period and the silence that counts as a hang. */
    private static final long HANG_PING_MS = 1_000, HANG_MS = 10_000;

    private SafeHandler thread;                               // "lumen-akhang"
    private volatile boolean armed;
    private volatile long pingAt;                             // uptime of the unanswered ping, 0 = answered
    private final Runnable pong = () -> pingAt = 0;
    private final Runnable check = this::check;

    /** Main thread. */
    void arm() {
        if (thread == null) thread = SafeHandler.newThread("lumen-akhang");
        pingAt = 0;
        armed = true;
        thread.removeCallbacks(check);
        thread.postDelayed(check, HANG_PING_MS);
    }

    /** Main thread. */
    void disarm() {
        armed = false;
        if (thread != null) thread.removeCallbacks(check);
    }

    /** "lumen-akhang", every HANG_PING_MS while armed: one ping in flight at a time. */
    private void check() {
        if (!armed) return;
        long now = SystemClock.uptimeMillis();
        long sent = pingAt;
        if (sent == 0) {
            pingAt = now;                                    // before the post: PONG may run at once
            Ui.main().post(pong);
        } else if (now - sent > HANG_MS) {
            hangs(now - sent);
            return;
        }
        thread.postDelayed(check, HANG_PING_MS);
    }

    /** "lumen-akhang": the main thread is stuck with the overlay up: log its stack, restart the process. */
    private void hangs(long silentMs) {
        if (!armed) return;
        Thread main = Looper.getMainLooper().getThread();
        Log.e(TAG, "main thread silent for " + silentMs + " ms with the AK overlay up (state " + main.getState()
                + "); main thread stack:");
        for (StackTraceElement f : main.getStackTrace()) Log.e(TAG, "    at " + f);   // one line each: no 4 KB cut
        if (Debug.isDebuggerConnected()) {
            Log.w(TAG, "debugger attached: process not restarted");
            armed = false;
            return;
        }
        Log.e(TAG, "restarting the projector process (persistent: the system starts it again; the overlay goes with it)");
        Process.killProcess(Process.myPid());
    }
}
