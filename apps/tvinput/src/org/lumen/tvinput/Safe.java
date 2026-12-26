// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

import android.util.Log;

/**
 * Crash shields. This is a persistent process: an exception that escapes any Looper (main thread,
 * the HAL worker, a binder callback) kills the whole process, and ActivityManager restarts a
 * persistent app immediately (RescueParty is off on this image), which would be a crash loop.
 * Every entry point therefore runs its body through {@link #run} or a {@link #wrap}ped Runnable.
 */
final class Safe {
    private Safe() {}

    static void run(String tag, String what, Runnable body) {
        try {
            body.run();
        } catch (Throwable t) {
            try {
                Log.e(tag, what + " failed", t);
            } catch (Throwable ignored) {
                // an error whose own text throws: the app goes on without the line
            }
        }
    }

    /** Returns a new Runnable; keep the returned instance if it must be removed from a Handler later. */
    static Runnable wrap(final String tag, final String what, final Runnable body) {
        return () -> run(tag, what, body);
    }
}
