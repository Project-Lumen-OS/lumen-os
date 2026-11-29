// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.os;

public final class Looper {
    private static final Looper MAIN = new Looper();
    /** Test only: the thread that counts as the main thread (null: none, every caller is off the main thread). */
    public static volatile Thread main;
    public static Looper getMainLooper() { return MAIN; }
    public static Looper myLooper() { return onMain() ? MAIN : null; }
    public boolean isCurrentThread() { return this == MAIN && onMain(); }
    private static boolean onMain() { return main != null && main == Thread.currentThread(); }
}
