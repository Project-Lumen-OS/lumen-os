// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * The HDMI receiver's own report of the signal on screen (HdmiRxInfo): one request at a time, one answer for everybody,
 * for the panel, for Lumen Core's signal.info, the 3D facts and the colour space label. It decides when the image's bridge
 * is asked and which answer belongs to what is on screen.
 *
 * <p>The values must follow the source live, also when only the colour format, depth or range changes (RGB to YUV 4:2:2 at
 * the same 3840x2160 60 Hz raises no vendor event and no new timing, and the dump has no change flag). So, while somebody
 * wants it:
 * <ul>
 *   <li>at once when nobody asked before; {@link #SETTLE_MS} after the signal changed and stayed the same;</li>
 *   <li>again at the shortest period anybody named ({@link Need#ONCE}: once per signal), and at once for one that asks
 *       ({@link #ask});</li>
 *   <li>never closer than {@link #GAP_MS}: the bridge answers a closer request "busy". Busy is no report about the
 *       signal: what is known stays, the question goes out again after the gap;</li>
 *   <li>after a failed answer sooner than a long period says, but less and less often.</li>
 * </ul>
 * An answer counts only for the signal it was asked for, and shows only for the HDMI port on screen (the model's port map)
 * and with the same size. Pure, host tested; one thread, the state's.
 */
final class ReceiverReport {
    static final long SETTLE_MS = 1_000L;
    /** the bridge's own floor (image/lumen_hdmirx.sh MIN_GAP_CS 90) with a little margin */
    static final long GAP_MS = 950L;
    /** the pause after a failed answer where the period is longer, doubled up to the longest */
    static final long RETRY_MS = 5_000L, RETRY_MAX_MS = 60_000L;
    /** an open request is given up after this (HdmiRxBridge answers within its own limit) */
    static final long LOST_MS = 10_000L;

    /** No port of the receiver. */
    static final int NO_PORT = -1;

    /** One question to the image's bridge; the answer comes later on the same thread. */
    interface Bridge {
        /** {@code silent}: the bridge also writes down for the problem report what every port sees, because nothing comes on this one; {@link #NO_PORT} = no. */
        void ask(int silent, Consumer<Answer> cb);
    }

    /** What the bridge said: a report, nothing, or that it is busy. */
    static final class Answer {
        static final Answer BUSY = new Answer(null), NONE = new Answer(null);
        final HdmiRxInfo info;

        private Answer(HdmiRxInfo info) { this.info = info; }

        static Answer of(HdmiRxInfo info) { return info == null ? NONE : new Answer(info); }
    }

    /** One that asked: it takes a report at most {@code maxAge} old, or null once a request for it failed. */
    private record Asked(long maxAge, Consumer<HdmiRxInfo> cb) { }

    private final Bridge bridge;
    private final LongSupplier clock;
    private final List<Asked> asked = new ArrayList<>();
    /** the signal now (null = no HDMI input on screen), since when, and its MStar port (-1 = not in the model's map) */
    private String key;
    private long since;
    private int port = NO_PORT;
    /** the open request: its number (0 = none), its signal and time (-1 = nobody asked yet), and whether it was busy */
    private long open, seq;
    private String openFor;
    private long openAt = -1;
    private boolean busy;
    /** the next request writes down what the ports see ({@link #look}), the open one does */
    private boolean look, openLook;
    /** the last answer: for which signal, when, the report (null = it failed), and how many failed in a row for it */
    private String readFor;
    private long readAt;
    private HdmiRxInfo read;
    private int failures;

    /** {@code clock}: uptime ms. */
    ReceiverReport(Bridge bridge, LongSupplier clock) {
        this.bridge = bridge;
        this.clock = clock;
    }

    /** The signal on screen now ({@code key} changes with it) on MStar port {@code port}; a change drops the old report. */
    void signal(String key, int port) {
        this.port = port;
        if (Objects.equals(key, this.key)) return;
        this.key = key;
        since = clock.getAsLong();
        busy = false;
    }

    /** Nobody wants it any more: forget everything, a late answer is dropped. */
    void reset() {
        key = null;
        port = NO_PORT;
        look = false;
        open = 0;
        openAt = -1;
        busy = false;
        readFor = null;
        read = null;
        failures = 0;
    }

    /** One report at most {@code maxAge} old for the signal on screen, null when there is none (no input, no answer). */
    void ask(long maxAge, Consumer<HdmiRxInfo> cb) { asked.add(new Asked(maxAge, cb)); }

    /** Nothing comes from the input on screen: a request of its own has the bridge write down what the ports see. Its report is for nobody. */
    void look() { look = true; }

    /** Somebody still waits for an answer, or a look has not gone out. */
    boolean awaited() { return look || !asked.isEmpty(); }

    /**
     * Serves who asked and sends the request that is due. {@code every}: the period of the standing needs
     * ({@link Need#NEVER} = none); {@code changed} runs when an answer came.
     */
    void step(long every, Runnable changed) {
        long now = clock.getAsLong();
        if (open != 0 && now - openAt >= LOST_MS) answered(open, Answer.NONE);
        serve(now);
        if (key == null || port < 0) look = false;                         // no input on screen, or one that is not in the model's map
        if (!due(every, now)) return;
        final long id = open = ++seq;
        openFor = key;
        openAt = now;
        busy = false;
        openLook = look;
        look = false;
        bridge.ask(openLook ? port : NO_PORT, a -> {
            answered(id, a);
            changed.run();
        });
    }

    /** Who can take what is known: a report young enough, or none at all without an HDMI input on screen. */
    private void serve(long now) {
        List<Asked> done = new ArrayList<>();
        for (Asked a : asked) if (key == null || (current() && now - readAt <= a.maxAge)) done.add(a);
        tell(done);
    }

    private void tell(List<Asked> who) {
        List<Asked> now = new ArrayList<>(who);
        asked.removeAll(now);
        for (Asked a : now) a.cb.accept(forPort());
    }

    private boolean current() { return key != null && key.equals(readFor); }

    private boolean due(long every, long now) {
        if (key == null || open != 0 || (openAt >= 0 && now - openAt < GAP_MS)) return false;
        if (awaited()) return true;
        if (every == Need.NEVER) return false;
        if (busy || openAt < 0) return true;                               // no answer yet, or nobody asked before
        if (!current()) return now - since >= SETTLE_MS;                   // a new signal, once it is stable
        long wait = failures == 0 ? every : Math.min(every, Math.min(RETRY_MAX_MS, RETRY_MS << Math.min(failures - 1, 4)));
        return now - openAt >= wait;
    }

    private void answered(long id, Answer a) {
        if (id != open) return;                                            // reset meanwhile, or given up
        open = 0;
        if (a == Answer.BUSY) {
            busy = true;
            look |= openLook;
            return;
        }
        if (!openFor.equals(key)) return;                                  // the signal changed while it was asked
        failures = usable(a.info) ? 0 : current() ? failures + 1 : 1;
        readFor = openFor;
        readAt = clock.getAsLong();
        read = a.info;
        tell(asked);                                                       // everybody who waited, also for a failed one
    }

    /** A report of the port on screen; another port's report says nothing about this signal. */
    private boolean usable(HdmiRxInfo i) { return i != null && port >= 0 && i.port == port; }

    /** The report of the signal and the port on screen whatever its size (a 3D timing is larger than its picture). */
    private HdmiRxInfo forPort() { return current() && usable(read) ? read : null; }

    /** The report that may be shown beside a picture of {@code w} x {@code h}, null = none. */
    HdmiRxInfo shown(int w, int h) {
        HdmiRxInfo i = forPort();
        return i != null && i.usable() && i.sameSize(w, h) ? i : null;
    }
}
