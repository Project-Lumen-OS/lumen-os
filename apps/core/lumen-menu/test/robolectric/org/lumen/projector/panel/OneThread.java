// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import org.lumen.menu.FeatureStore;

/** The store of a test: everything happens at once on the test's thread, only what waits goes to the main looper. */
final class OneThread implements FeatureStore.Threads {
    @Override public void main(Runnable r) { r.run(); }

    @Override public void later(Runnable r, long ms) { new Handler(Looper.getMainLooper()).postDelayed(r, ms); }

    @Override public void work(Runnable r) { r.run(); }

    @Override public long now() { return SystemClock.uptimeMillis(); }
}
