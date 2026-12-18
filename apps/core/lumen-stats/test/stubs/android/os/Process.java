// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.os;

/** Host test stand-in: the statistics client lowers its thread's priority (android.jar's throws). */
public final class Process {
    private Process() {}

    public static final int THREAD_PRIORITY_BACKGROUND = 10;

    public static void setThreadPriority(int priority) {}
}
