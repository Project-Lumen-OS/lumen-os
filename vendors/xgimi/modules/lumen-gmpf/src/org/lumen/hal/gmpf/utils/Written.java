// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hal.gmpf.utils;

import android.os.SystemClock;

/** A value whose getter lags behind its setter: for a while after a write that the vendor took, the write is what it has. Any thread. */
public final class Written<T> {
    private final long lagMs;
    private T value;
    private long at;

    public Written(long lagMs) { this.lagMs = lagMs; }

    /** The vendor took {@code v}. */
    public synchronized void took(T v) {
        value = v;
        at = SystemClock.uptimeMillis();
    }

    /** What was just written, null once the getter says it itself. */
    public synchronized T now() { return value != null && SystemClock.uptimeMillis() - at < lagMs ? value : null; }

    /** The vendor that took it is gone. */
    public synchronized void forget() { value = null; }
}
