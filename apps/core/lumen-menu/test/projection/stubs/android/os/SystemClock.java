// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.os;

/** Host stub of SystemClock: a clock the test can set (uptimeMillis), so animated views draw a fixed frame. */
public final class SystemClock {
    public static long now = 0;

    private SystemClock() {}

    public static long uptimeMillis() { return now; }
}
