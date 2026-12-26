// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmi;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The input on the projector's video window: the one place that knows it and switches it. The vendor's TV input HAL only
 * hands out a sideband handle. On stock the HDMI player connects its port to the window itself (switchInputSource) when it
 * starts, and gives the window back (source {@value #MEDIA}) when it leaves. The HDMI app of Lumen (org.lumen.tvinput)
 * makes no vendor calls, so this class follows the ports that it shows.
 *
 * <ul>
 *   <li>A session of the HDMI app opened or closed ({@link #onSession}, {@link #onShown}): one decision
 *       {@value #SETTLE_MS} ms later. A newer event takes the place of a waiting one, which swallows the close and open
 *       when one session hands its port to another.</li>
 *   <li>The decision reads which ports are shown now. The target is the source of that port (of the port opened last when
 *       there are several), {@link #MEDIA} when there is none. The vendor is called only when the target is not the last
 *       source sent, or, when that is not known, not the one it reads. Unknown ports send nothing and are asked again.</li>
 *   <li>A connect of the HAL: the vendor's state is not known any more, the same decision.</li>
 *   <li>The screen comes on: only a repair, HDMI on the window without a session gives it back. Never a switch to HDMI,
 *       the new session of the HDMI app does that.</li>
 *   <li>A standby with the light off and Android awake gets no HDMI picture and no HDMI sound behind the black screen: a
 *       switch to a port waits until it ends. A switch back to {@link #MEDIA} goes out at once.</li>
 *   <li>A call that did not reach the vendor does not count as sent, the next event tries again. One that the vendor refused, and whose
 *       source it does not read back, is decided once more after {@value #ASK_AGAIN_MS} ms.</li>
 * </ul>
 *
 * Listeners hear the port after every decision, also while a standby holds the switch. Plain Java: threads, vendor calls and
 * the HDMI app are the {@link Host}'s.
 */
public final class InputWindow {
    /** The vendor source of the apps: no HDMI input on the window. */
    public static final int MEDIA = 0;
    /** No HDMI port. */
    public static final int NONE = 0;
    static final long SETTLE_MS = 150, ASK_AGAIN_MS = 1_000;
    static final int ASK_AGAIN_MAX = 5;
    /** The largest port number of a projector (TvInputHardwareInfo numbers them from 1). */
    static final int MAX_PORT = 4;
    private static final int UNKNOWN = -1;

    /** The calls of one projector, on its HAL thread only. */
    public interface Vendor {
        /** getCurrentInputSource */
        int read() throws Exception;

        /** switchInputSource. Returns the vendor's answer; throws only when the call did not reach the vendor. */
        boolean switchTo(int source) throws Exception;

        /** A port follows a source that is none: what the stock player does as it starts. */
        default void beforePort() {}

        /** Right before every switch. */
        default void beforeSwitch(int source) {}

        /** Right after a switch that reached the vendor, with its answer. */
        default void afterSwitch(int source, boolean accepted) {}
    }

    /** One projector's side: its threads, its ports and the HDMI app. */
    public interface Host {
        /** The vendor source of a port, -1 for a port that this projector does not have. */
        int sourceOf(int port);

        /** Runs {@code job} on the HAL thread after {@code ms}, not at all while the HAL is not connected. */
        void run(Job job, long ms);

        /** Runs {@code r} on the HAL thread after every connect of the HAL. */
        void onConnect(Runnable r);

        /** The ports that the HDMI app shows: [] none, null unknown. */
        int[] shown();

        /** A standby with the light off and Android awake. */
        boolean standby();

        void log(String line, boolean problem);
    }

    /** Work on the HAL thread. */
    public interface Job {
        void run(Vendor v) throws Exception;
    }

    /** One read of the vendor's input source, on the HAL thread. */
    public interface Source {
        int read() throws Exception;
    }

    /** Hears the HDMI port that is shown ({@link #NONE} for none) after every decision, on the HAL thread: it only posts. */
    public interface Listener {
        void onPort(int port);

        /**
         * On the HAL thread, right before the window leaves the input of {@code port}: the last moment for a write that the
         * vendor takes for the input on the window only. The switch waits for the return.
         */
        default void beforeLeave(int port) {}
    }

    private static final InputWindow WINDOW = new InputWindow();

    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    /** The newest decision asked for: an older one that still waits does nothing. */
    private final AtomicInteger turn = new AtomicInteger();
    private volatile Host host;
    /** A switch to a port waits for the end of the standby. */
    private volatile boolean held;
    /** The port opened last, shown first when there are several. */
    private volatile int newest;
    /** The port of the last decision. */
    private volatile int session = NONE;
    /** The source on the window: the last one that reached the vendor, else the last one read. */
    private volatile int source = UNKNOWN;
    /** The ports of the last {@link #onShown}. */
    private int[] before = new int[0];

    InputWindow() {}

    /** The window of this projector. */
    public static InputWindow get() {
        return WINDOW;
    }

    /** App start, once. */
    public synchronized void install(Host h) {
        if (host != null) return;
        host = h;
        h.onConnect(() -> {
            source = UNKNOWN;
            decideIn(0, "HAL connect", 0);
        });
        h.log("armed: the input window follows the sessions of the HDMI app", false);
    }

    /** Also hears the port that is shown already. */
    public void addListener(Listener l) {
        listeners.add(l);
        if (session != NONE) l.onPort(session);
    }

    // ================================================================== what is on the window (any thread)

    /** The HDMI port on the video window, {@link #NONE} for the apps or when it is not known. */
    public int port() {
        return portOf(source);
    }

    /** HAL thread: the HDMI port on the window right now by the vendor's own answer, {@link #NONE} for none and without an answer. */
    public int port(Source vendor) {
        Host h = host;
        return h == null ? NONE : portOf(read(h, vendor));
    }

    /** The HDMI port that the HDMI app shows, {@link #NONE} for none. In a standby its picture is not on the window. */
    public int session() {
        return session;
    }

    /** The light is off while Android is awake. */
    public boolean standby() {
        Host h = host;
        return h != null && h.standby();
    }

    /** One line for a diagnostics page. */
    public String describe() {
        return "source " + source + ", the HDMI app shows " + (session == NONE ? "no port" : "HDMI " + session)
                + (held ? ", the switch waits for the end of the standby" : "");
    }

    /**
     * HAL thread: an HDMI input is on the window right now. The vendor's own answer counts. Only when it gives none, an
     * open session of the HDMI app does.
     */
    public boolean onHdmi(Source vendor) {
        Host h = host;
        if (h == null) return false;
        int now = read(h, vendor);
        if (now >= 0) return portOf(now) != NONE;
        int[] ports = h.shown();
        return ports != null && ports.length > 0;
    }

    /** {@link #onHdmi(Source)} right before {@code write}, which the vendor keeps for the input on the window. */
    public boolean onHdmi(Source vendor, String write) {
        if (onHdmi(vendor)) return true;
        Host h = host;
        if (h != null) h.log(write + " refused: no HDMI input on the window", false);
        return false;
    }

    // ================================================================== events (any thread)

    /** The HDMI app: a session took (active) or gave back the hardware of {@code port}. */
    public void onSession(int port, boolean active) {
        if (active) newest = port;
        decideIn(SETTLE_MS, "session HDMI " + port + (active ? " opened" : " closed"), 0);
    }

    /** The HDMI app shows {@code ports} now (one that tells the ports, not the session). */
    public void onShown(int[] ports) {
        synchronized (this) {
            for (int p : ports) if (!contains(before, p)) newest = p;
            before = ports.clone();
        }
        decideIn(SETTLE_MS, "HDMI ports shown " + java.util.Arrays.toString(ports), 0);
    }

    public void onScreenOn() {
        Host h = host;
        if (h == null || h.standby()) return;
        if (held) decideIn(SETTLE_MS, "HDMI session held during the standby", 0);
        else h.run(this::repair, 0);
    }

    /** The standby ended with the light on: a switch that waited is decided now. */
    public void onStandbyEnd() {
        if (held) decideIn(SETTLE_MS, "standby ended", 0);
    }

    // ================================================================== decisions (HAL thread)

    private void decideIn(long ms, String why, int asked) {
        Host h = host;
        if (h == null) return;                                  // before the start: decided at the connect
        final int mine = turn.incrementAndGet();
        h.run(v -> {
            if (mine == turn.get()) decide(h, v, why, asked);
        }, ms);
    }

    private void decide(Host h, Vendor v, String why, int asked) {
        int[] ports = h.shown();
        if (ports == null) {
            h.log("ports of the HDMI app unknown (" + why + "): nothing sent", true);
            if (asked < ASK_AGAIN_MAX) decideIn(ASK_AGAIN_MS, why, asked + 1);
            return;
        }
        session = pick(ports);
        if (!follow(h, v, session, why) && asked == 0) decideIn(ASK_AGAIN_MS, why, 1);
        tell();
    }

    /** False when the vendor refused the switch. */
    private boolean follow(Host h, Vendor v, int port, String why) {
        int target = port == NONE ? MEDIA : h.sourceOf(port);
        if (target < 0) {
            h.log("HDMI " + port + " has no vendor source (" + why + "): nothing sent", true);
            return true;
        }
        held = target != MEDIA && h.standby();
        if (held) {
            h.log("HDMI " + port + " shown during the standby (" + why + "): the switch waits until it ends", false);
            return true;
        }
        int now = source < 0 ? read(h, v::read) : source;
        if (now == target) {
            source = target;
            return true;
        }
        if (target != MEDIA && portOf(now) == NONE) step(h, v::beforePort);
        return send(h, v, now, target, why + (now < 0 ? "" : ", was " + now));
    }

    /** HDMI is on the window and the HDMI app shows none: the window goes back to the apps. */
    private void repair(Vendor v) {
        Host h = host;
        int now = read(h, v::read);
        if (now < 0) return;
        source = now;
        if (portOf(now) == NONE) return;
        int[] ports = h.shown();
        if (ports == null || ports.length > 0) return;
        send(h, v, now, MEDIA, "screen on, source " + now + " without an HDMI session");
        session = NONE;
        tell();
    }

    /** False when the vendor refused it. */
    private boolean send(Host h, Vendor v, int from, int to, String why) {
        final int left = portOf(from);
        if (left != NONE) for (Listener l : listeners) step(h, () -> l.beforeLeave(left));
        step(h, () -> v.beforeSwitch(to));
        final boolean accepted;
        try {
            accepted = v.switchTo(to);
        } catch (Throwable t) {
            h.log("source " + to + " not delivered (" + why + "): " + t, true);
            return true;
        }
        final boolean there = accepted || read(h, v::read) == to;
        source = there ? to : UNKNOWN;
        h.log("source " + to + " -> " + accepted + " (" + why + ")", !there);
        step(h, () -> v.afterSwitch(to, accepted));
        return there;
    }

    /** What a projector does around a switch: a failure there never stops the switch. */
    private static void step(Host h, Runnable r) {
        try {
            r.run();
        } catch (Throwable t) {
            h.log("step beside the switch: " + t, true);
        }
    }

    private void tell() {
        for (Listener l : listeners) {
            try {
                l.onPort(session);
            } catch (Throwable t) {
                host.log("listener: " + t, true);
            }
        }
    }

    private int pick(int[] ports) {
        if (ports.length == 0) return NONE;
        return contains(ports, newest) ? newest : ports[0];
    }

    /** The port of a vendor source, {@link #NONE} for a source that is no port. */
    private int portOf(int vendorSource) {
        Host h = host;
        if (h == null || vendorSource <= MEDIA) return NONE;
        for (int p = 1; p <= MAX_PORT; p++) if (h.sourceOf(p) == vendorSource) return p;
        return NONE;
    }

    private static int read(Host h, Source vendor) {
        try {
            return vendor.read();
        } catch (Throwable t) {
            h.log("input source not read: " + t, true);
            return UNKNOWN;
        }
    }

    private static boolean contains(int[] a, int v) {
        for (int x : a) if (x == v) return true;
        return false;
    }
}
