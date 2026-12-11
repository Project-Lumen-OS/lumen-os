// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;

import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Host shim of the app's Hal with the rules of the real one (apps/LumenProjector/core Hal.java): a task runs on the lumen-hal
 * queue, it is dropped when the HAL is not connected at that moment (ifSkipped then runs there), a throwing task is
 * logged, a query answers null when the HAL is down or the read throws, connect listeners run on lumen-hal after every
 * (re)connect.
 */
public final class Hal {
    public interface Task { void run(GmpfClient gmpf, Gmpf2Client gmpf2) throws Exception; }
    public interface Query<T> { T run(GmpfClient gmpf, Gmpf2Client gmpf2) throws Exception; }
    public interface Result<T> { void onResult(T value); }
    public interface FocusEventListener { void onFocusEvent(int type, String value); }

    public static final GmpfClient G = new GmpfClient();
    public static final Gmpf2Client G2 = new Gmpf2Client();
    public static boolean connected = true;
    private static final SafeHandler HAL = new SafeHandler("lumen-hal");
    private static final CopyOnWriteArrayList<Runnable> CONNECT = new CopyOnWriteArrayList<>();
    private static final CopyOnWriteArrayList<FocusEventListener> FOCUS = new CopyOnWriteArrayList<>();

    private Hal() {}
    public static boolean isReady() { return connected; }
    public static boolean run(Task t) { return HAL.post(() -> exec(t)); }
    public static boolean runDelayed(Task t, long delayMs) { return runDelayed(t, delayMs, null); }
    public static boolean runDelayed(Task t, long delayMs, Runnable ifSkipped) {
        return HAL.postDelayed(() -> {
            if (!exec(t) && ifSkipped != null) {
                try { ifSkipped.run(); } catch (Throwable e) { android.util.Log.w("Hal", "ifSkipped: " + e); }
            }
        }, delayMs);
    }
    public static <T> void query(Query<T> q, Result<T> r) {
        HAL.post(() -> {
            T v = null;
            if (connected) {
                try { v = q.run(G, G2); } catch (Throwable e) { android.util.Log.w("Hal", "query: " + e); }
            }
            final T out = v;
            Ui.main().post(() -> r.onResult(out));
        });
    }
    private static boolean exec(Task t) {
        if (!connected) {
            android.util.Log.i("Hal", "HAL not connected, task skipped");
            return false;
        }
        try { t.run(G, G2); } catch (Throwable e) { android.util.Log.w("Hal", "task: " + e); }
        return true;
    }
    public static void addConnectedListener(Runnable r) { CONNECT.addIfAbsent(r); }
    public static void addFocusEventListener(FocusEventListener l) { FOCUS.addIfAbsent(l); }

    /** Test: the app process starts again, nothing is registered yet. */
    public static void forget() {
        CONNECT.clear();
        FOCUS.clear();
    }

    /** Test: the HAL service is back, the connect listeners run on lumen-hal. */
    public static void reconnect() {
        connected = true;
        HAL.post(() -> { for (Runnable r : CONNECT) r.run(); });
    }
}
