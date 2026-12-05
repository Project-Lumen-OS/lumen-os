// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.os;

public final class SystemClock {
    /** The test's elapsedRealtime (ms); negative: the host clock. */
    public static long elapsed = -1;

    public static long uptimeMillis() { return System.nanoTime() / 1000000L; }

    public static long elapsedRealtime() { return elapsed >= 0 ? elapsed : System.nanoTime() / 1000000L; }
}
