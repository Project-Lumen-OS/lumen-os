// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.os;

/** Host test stand-in for android.os.SystemClock (android.jar's throws): a clock the test sets (test/run.sh). */
public final class SystemClock {
    private SystemClock() {}

    public static volatile long elapsed;

    public static long elapsedRealtime() {
        return elapsed;
    }
}
