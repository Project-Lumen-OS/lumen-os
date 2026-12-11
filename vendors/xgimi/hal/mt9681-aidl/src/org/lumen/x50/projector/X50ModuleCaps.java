// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import org.lumen.aipq.FrameStats;

/**
 * What the MT9681 family gives Lumen Store modules beyond the menu (lumen-core CoreCalls.Capability,
 * the design notes): "frames", statistics of the frame on screen from ONE capture for every module
 * (MediaTek's stock VSS service through the family's one HAL client, {@link Capture} = VssFrames), never the frame
 * itself; and "dble", the vendor's dynamic black off at runtime with the state it had marked first, then given back
 * (X50DynamicLight's RAM mark: the stored DBLE choice never changes; no new HAL call).
 *
 * <p>frames verbs: "info" (capture size), "lit" (the lit pixels under a black level: Turn off light on black frames),
 * "stats" (mean, bright end, rows between bars, luma histogram: Dynamic laser; while a lit client captures, the stats of
 * its frame, as the one capture before), "level" (level 1: the brightest 0.05 %, ClipGuard), "close". Each good frame
 * renews the module's light lease (LightGovernor.renew). Both capabilities are leases: a client that stops calling for
 * {@link #LEASE_MS} or dies is dropped (the capture closes with its last client, DBLE comes back). While Dynamic laser
 * runs it owns DBLE: "dble.off" answers busy. Plain Java: App registers the two verb sets as CoreCalls capabilities.
 *
 * <p>Per frame (ClipGuard's scene rules): every capture, whoever asked for it, gets the next frame number; "stats" and
 * "level" answer with it ("seq"), the frame's age ("age_ms"), what the capture took ("capture_ms", the real rate per
 * model: the capture is a pull, one frame per call, as fast as the vendor's captureOneSync returns) and "peak" (the
 * brightest 0.05 %, DBLE's own measure). The dble answers carry "dble_ms", what the vendor's last DBLE call took on the
 * HAL thread (off = read + write, back = one write), so a module can see the switch's cost on its model.
 */
final class X50ModuleCaps {
    static final long LEASE_MS = 3000L;
    /** The bright area a TITAN's DBLE counts: 5 parts per ten thousand (0.05 %, FenceMan's measurement). */
    static final int DBLE_AREA = 5;
    /** Stats of the lit client's frame are fresh this long (3 frames of Dynamic laser, as VssLightFrames had it). */
    static final long STATS_AGE_MS = 300L;
    /** The bar luma and the subtitle band of "level" (dynamic_light.tsv: bar_luma 24, subtitle 120). */
    static final int LEVEL_BAR = 24, LEVEL_SUBTITLE = 120;

    /** The vendor's dynamic black as the leases use it. */
    interface Dble {
        void off();

        void back();

        /** Another Lumen option holds DBLE now (Dynamic laser). */
        boolean busy();
    }

    /** The family's one capture (VssFrames): one VSS session, a frame per call. */
    interface Capture {
        boolean open() throws Exception;

        /** One frame: its lit pixels under ({@code black}, {@code noiseMax}, {@code allow}), negative when it failed. */
        int next(int black, int noiseMax, int allow) throws Exception;

        /** The stats of each captured frame are wanted ({@code bar} &lt; 0: no more). */
        void wantStats(int bar, int subtitle);

        /** The stats of the last captured frame when at most {@code maxAgeMs} old, else null. */
        FrameStats lastStats(long now, long maxAgeMs);

        void close();

        int width();

        int height();
    }

    private final Capture capture;
    private final Dble dble;
    private final Executor hal;
    private final LongSupplier clock;
    private final Consumer<Object> renew;
    private final BooleanSupplier userOff;
    private boolean open, dbleOff;
    private long dbleAt;
    private final Map<Object, Long> clients = new HashMap<>();
    private Object litClient;
    private long litAt = -1;
    /** The last captured frame: its number, when it was taken, what the capture took. */
    private long seq;
    private long frameAt = -1;
    private int captureMs = -1;
    /** What the vendor's last DBLE call took, ms; -1 none yet. */
    private volatile int dbleMs = -1;

    /**
     * @param renew   a module's good frame renews its light lease (LightGovernor.renew)
     * @param userOff the user's own Turn off screen holds the light off (lit answers it: one call per frame)
     */
    X50ModuleCaps(Capture capture, Dble dble, Executor hal, LongSupplier clock, Consumer<Object> renew,
            BooleanSupplier userOff) {
        this.capture = capture;
        this.dble = dble;
        this.hal = hal;
        this.clock = clock;
        this.renew = renew;
        this.userOff = userOff;
    }

    /** The family's Dble: X50DynamicLight's runtime off and back with its mark, busy while Dynamic laser runs. */
    static Dble vendorDble() {
        return new Dble() {
            @Override public void off() { X50DynamicLight.dbleOff(); }

            @Override public void back() { X50DynamicLight.dbleBack(); }

            @Override public boolean busy() { return X50DynamicLight.on(); }
        };
    }

    static String[] frameVerbs() { return new String[] {"info", "lit", "stats", "level", "close"}; }

    Map<String, String> frameLimits() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("width", String.valueOf(capture.width()));
        m.put("height", String.valueOf(capture.height()));
        m.put("hist_bins", String.valueOf(FrameStats.BINS));
        m.put("zones", "0");
        m.put("lease_ms", String.valueOf(LEASE_MS));
        m.put("raw", "never");
        m.put("rate", "pull");
        m.put("per_frame", "seq,age_ms,capture_ms,mean,peak,high,hist");
        return m;
    }

    /** "frames": one verb for {@code client}; null = no such verb. */
    Map<String, Object> frames(String verb, Map<String, Object> args, Object client) throws Exception {
        Map<String, Object> r = new HashMap<>();
        switch (verb) {
            case "info":
                r.put("width", capture.width());
                r.put("height", capture.height());
                return r;
            case "lit":
                r.put("lit", lit(client, arg(args, "black", 16), arg(args, "noise_max", 64), arg(args, "allowance", 0)));
                r.put("user_off", userOff.getAsBoolean());
                return r;
            case "stats": {
                FrameStats s;
                synchronized (this) {
                    s = stats(client, arg(args, "bar", LEVEL_BAR), arg(args, "subtitle", LEVEL_SUBTITLE));
                    if (s != null) frameKeys(r);
                }
                if (s != null) {
                    r.put("peak", s.bright(DBLE_AREA));
                    r.put("mean", s.mean);
                    r.put("high", s.high);
                    r.put("top", s.top);
                    r.put("bottom", s.bottom);
                    r.put("hist", s.hist.clone());
                    r.put("pixels", s.pixels);
                }
                return r;
            }
            case "level":
                synchronized (this) {
                    int lv = level(client);
                    r.put("level", lv);
                    if (lv >= 0) frameKeys(r);
                }
                return r;
            case "close":
                closeFor(client);
                return r;
            default:
                return null;
        }
    }

    /** "dble": verbs "off" (renewed while called; "busy" when another option holds DBLE) and "back"; null = no such verb. */
    Map<String, Object> dble(String verb) {
        Map<String, Object> r = new HashMap<>();
        if ("off".equals(verb)) r.put("busy", !off());
        else if ("back".equals(verb)) back();
        else return null;
        r.put("dble_ms", dbleMs);
        return r;
    }

    private boolean ensureOpen() throws Exception {
        if (!open) open = capture.open();
        return open;
    }

    /** A frame now and its lit pixels (Turn off light on black frames), negative when the capture failed. */
    synchronized int lit(Object client, int black, int noiseMax, int allow) throws Exception {
        long now = clock.getAsLong();
        clients.put(client, now);
        litClient = client;
        litAt = now;
        if (!ensureOpen()) return -1;
        long t0 = clock.getAsLong();
        int n = capture.next(black, noiseMax, allow);
        if (n >= 0) {
            took(t0);
            renew.accept(client);
        }
        return n;
    }

    /** The stats of the frame on screen: the lit client's frame while it captures, else a frame of its own. */
    synchronized FrameStats stats(Object client, int bar, int subtitle) throws Exception {
        long now = clock.getAsLong();
        clients.put(client, now);
        capture.wantStats(bar, subtitle);
        FrameStats s;
        if (litClient != null && !litClient.equals(client) && litAt >= 0 && now - litAt <= STATS_AGE_MS) {
            s = capture.lastStats(now, STATS_AGE_MS);
        } else {
            if (!ensureOpen()) return null;
            long t0 = clock.getAsLong();
            if (capture.next(16, 64, 0) < 0) return null;
            took(t0);
            s = capture.lastStats(clock.getAsLong(), STATS_AGE_MS);
        }
        if (s != null) renew.accept(client);
        return s;
    }

    /** A frame was captured (the capture started at {@code t0}): the next frame number, its time, what it took. */
    private void took(long t0) {
        long t = clock.getAsLong();
        seq++;
        frameAt = t;
        captureMs = (int) Math.max(0, t - t0);
    }

    /** The last frame's number, age and capture time into an answer. */
    private void frameKeys(Map<String, Object> r) {
        r.put("seq", seq);
        r.put("age_ms", (int) Math.max(0, clock.getAsLong() - frameAt));
        r.put("capture_ms", captureMs);
    }

    synchronized int level(Object client) throws Exception {
        FrameStats s = stats(client, LEVEL_BAR, LEVEL_SUBTITLE);
        return s == null ? -1 : s.bright(DBLE_AREA);
    }

    /** DBLE off for the lease; false when another option holds it. */
    synchronized boolean off() {
        if (dble.busy()) return false;
        dbleAt = clock.getAsLong();
        if (!dbleOff) {
            dbleOff = true;
            hal.execute(() -> timed(dble::off));
        }
        return true;
    }

    synchronized void back() {
        if (!dbleOff) return;
        dbleOff = false;
        hal.execute(() -> timed(dble::back));
    }

    /** One vendor DBLE call on the HAL thread, its time kept for the answers (dble_ms). */
    private void timed(Runnable call) {
        long t = clock.getAsLong();
        call.run();
        dbleMs = (int) Math.max(0, clock.getAsLong() - t);
    }

    /** A client lets go of the capture (frames.close, its death): the capture closes with its last client. */
    synchronized void closeFor(Object client) {
        clients.remove(client);
        if (client.equals(litClient)) {
            litClient = null;
            litAt = -1;
        }
        if (clients.isEmpty()) closeFrames();
    }

    synchronized void closeFrames() {
        if (open) capture.close();
        open = false;
        capture.wantStats(-1, 0);
        clients.clear();
        litClient = null;
        litAt = -1;
    }

    /** The leases' watchdog (every second): an idle client is dropped (its capture closes), an idle DBLE comes back. */
    synchronized void tick() {
        long now = clock.getAsLong();
        clients.entrySet().removeIf(e -> now - e.getValue() > LEASE_MS);
        if (litClient != null && !clients.containsKey(litClient)) {
            litClient = null;
            litAt = -1;
        }
        if (open && clients.isEmpty()) closeFrames();
        if (dbleOff && now - dbleAt > LEASE_MS) back();
    }

    synchronized boolean held() { return dbleOff; }

    synchronized boolean capturing() { return open; }

    private static int arg(Map<String, Object> args, String key, int none) {
        Object v = args == null ? null : args.get(key);
        return v instanceof Integer ? (Integer) v : v instanceof Long ? (int) (long) (Long) v : none;
    }
}
