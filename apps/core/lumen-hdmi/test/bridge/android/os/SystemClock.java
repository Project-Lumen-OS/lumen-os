// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.os;

/** Host stub for EdidBridgeTest: virtual time; each sleep moves it and lets the test's bridge act. */
public final class SystemClock {
    public static long now;
    public static Runnable onSleep;

    private SystemClock() {}

    public static long uptimeMillis() { return now; }

    public static void sleep(long ms) {
        now += ms;
        Runnable r = onSleep;
        if (r != null) r.run();
    }
}
