// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.os;

/** Host stub for EdidBridgeTest: the thread the test names is the main thread. */
public final class Looper {
    private static final Looper MAIN = new Looper();
    public static volatile Thread main;

    private Looper() {}

    public static Looper getMainLooper() { return MAIN; }

    public static Looper myLooper() { return Thread.currentThread() == main ? MAIN : null; }
}
