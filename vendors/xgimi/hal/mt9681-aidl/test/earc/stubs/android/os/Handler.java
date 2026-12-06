// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.os;

import java.util.ArrayDeque;

/** Host stub: every handler of the scenario is one FIFO queue, run by {@link #drain} (the test's clock). */
public class Handler {
    private static final ArrayDeque<Runnable> Q = new ArrayDeque<>();

    public Handler(Looper l) {}
    public boolean post(Runnable r) { Q.add(r); return true; }
    public boolean postDelayed(Runnable r, long ms) { Q.add(r); return true; }

    /** Test: runs every queued task, also the ones they post. */
    public static void drain() {
        for (Runnable r; (r = Q.poll()) != null; ) r.run();
    }
}
