// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.os;

/** Stand-in: a named virtual thread. As on Android it has no looper before its start. */
public class HandlerThread {
    private final String name;
    private Looper looper;

    public HandlerThread(String name) { this.name = name; }

    public void start() { looper = new Looper(name); }

    public Looper getLooper() { return looper; }
}
