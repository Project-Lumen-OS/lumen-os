// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.os;

import org.lumen.hdmi.sim.Sim;

/** Stand-in: a looper is one virtual thread of {@link Sim}. The thread that a test names is the main thread. */
public final class Looper {
    private static final Looper MAIN = new Looper("main");
    public static volatile Thread main;
    final Sim.Thread thread;

    Looper(String name) { thread = Sim.thread(name); }

    public static Looper getMainLooper() { return MAIN; }

    public static Looper myLooper() { return Thread.currentThread() == main ? MAIN : null; }
}
