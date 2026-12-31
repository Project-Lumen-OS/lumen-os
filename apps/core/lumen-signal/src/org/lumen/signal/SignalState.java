// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The owner of what is known of the signal on screen, one per process ({@link #running}). It is the only caller of the
 * family's {@link SignalReader} and of the HDMI receiver bridge ({@link ReceiverReport}); the signal panel, Lumen Core's
 * capabilities (signal.info, colorspace, stereo, the frames feed) and through them every module see its {@link Signal} and
 * keep no copy.
 *
 * <p>How it works: a client says what it wants and how fresh ({@link Need}): the panel while it is open ({@link #want}),
 * Core for as long as somebody asks ({@link #follow}). The union of all needs is read once, at most SignalBudget calls per
 * second for everybody; who has to wait for a value ({@link #read}) gets it read at once and the periodic reads pay for it.
 * With no client nothing is read and nothing is known.
 *
 * <p>Everything known belongs to one signal, its generation. Another input, the vendor's signal event, another size and the
 * screen going off begin a new one: what the old signal told is gone at that moment and is read again, its size, rate and
 * HDR kind first. After the vendor's event the last picture stays published until the first read of the new signal (at most
 * {@link #HOLD_MS}), so a card does not blink. An answer to a question about an older signal is dropped.
 *
 * <p>Plain Java, host tested (SignalStateTest). One thread, the reader's callback thread (main); {@link #now},
 * {@link #running}, {@link #read}, {@link #follow}, {@link #readReceiver} and {@link #lease} are for every other thread.
 */
public final class SignalState {
    /** The process around it: its clock, its thread and what Android knows. */
    public interface Host {
        /** uptime ms */
        long now();

        /** Runs {@code r} on the state's thread, from any thread. */
        void post(Runnable r);

        /** Runs {@code r} on the state's thread in {@code ms}; an earlier call for the same one is dropped. */
        void later(Runnable r, long ms);

        /** Another thread waits until {@code done}, {@code ms} at the longest; false = it is not. */
        boolean await(CountDownLatch done, long ms) throws InterruptedException;

        /** The film that plays in the app in front now ({@code PlaybackEvidence}), null = none. */
        String playback();

        /** Reads the Android items (display mode, sound output, sound format) into {@code to}; no vendor call. */
        void android(Set<SignalItem> items, SignalValues to);

        void log(String line);
    }

    /** The vendor's events (GmTvManager): 0 "status:N" the input's signal, 13 "Hdrtype:N" after the picture reload. */
    public static final int EVENT_SIGNAL = 0, EVENT_HDR = 13;
    /** Stock TvHandler: the HDMI signal is stable (a new input, a new format), or it is gone. */
    static final String STABLE = "status:3";
    private static final String GONE = "status:1";

    static final long TICK_MS = 500L;
    /** The old picture may stay published this long after the vendor's event. */
    static final long HOLD_MS = 1_000L;
    /** A read without an answer for this long: what it was to tell is not known. */
    static final long READ_MS = 5_000L;
    /** A panel timing read older than this is gone. */
    static final long PANEL_MS = 5_000L;
    /** A client of {@link #follow} and {@link #lease} that does not come back for this long is gone. */
    public static final long LEASE_MS = 5_000L;
    /** After a single question the state stays this long: who looks twice in a row may get the same receiver report. */
    static final long KEEP_MS = 3_000L;

    private static final SignalValues BLANK = new SignalValues();
    /** What says which signal it is: read at once for a new one. */
    private static final List<SignalItem> FIRST = List.of(SignalItem.HDMI_INFO, SignalItem.HDR);
    /** What the vendor's event 13 may have changed. */
    private static final List<SignalItem> AFTER_RELOAD = List.of(SignalItem.HDR, SignalItem.DV_MODE, SignalItem.COLOR_SPACE);

    /** Who wants {@code need} read again and again, until a time. */
    private record Client(Need need, long until) { }

    /** Who waits for one picture that has all of {@code need}. */
    private record Waiter(Need need, long until, Consumer<Signal> cb) { }

    private static volatile SignalState sRunning;

    private final SignalReader reader;
    private final Host host;
    private final Set<SignalItem> items;
    private final int[] ports;
    private final boolean costly;
    private final ReceiverReport receiver;
    private final SignalBudget<SignalItem> budget = new SignalBudget<>(SignalItem.HAL);
    private final Map<Object, Client> clients = new LinkedHashMap<>();
    private final List<Waiter> waiters = new ArrayList<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final Runnable tick = this::step;

    private boolean awake, stepping, more;
    /** when the next tick is due (0 = none is), and how long a state without a client stays */
    private long nextTick, keepUntil;
    private long generation;
    /** the raw answers of this signal, when each item was tried last and when it was answered */
    private SignalValues known = new SignalValues();
    private final Map<SignalItem, Long> tried = new EnumMap<>(SignalItem.class), answered = new EnumMap<>(SignalItem.class);
    private SteadyRate steady = new SteadyRate();
    private Rate rate = Rate.NONE;
    private final LocalVideo film = new LocalVideo();
    /** until when the vendor's event holds the old picture, 0 = it does not */
    private long holdUntil;
    /** the read under way: its number (0 = none), when it was sent and what it asks */
    private long reading, reads, readAt;
    private List<SignalItem> asked = Collections.emptyList();

    private volatile Signal now = blank();

    /** {@code tsv}: the model's rows ({@link SignalItems}), what of them the reader has is what there is to know. */
    SignalState(SignalReader reader, String tsv, ReceiverReport.Bridge bridge, Host host) {
        this.reader = reader;
        this.host = host;
        this.items = Collections.unmodifiableSet(SignalItems.shown(SignalItems.parse(tsv), reader.items()));
        this.ports = SignalItems.ports(tsv);
        this.costly = SignalItems.costly(tsv);
        this.receiver = new ReceiverReport(bridge, host::now);
    }

    /** The state of this process, null before the app installed it and on a model without a reader. */
    public static SignalState running() { return sRunning; }

    static void run(SignalState s) { sRunning = s; }

    // ------------------------------------------------------------------ what there is

    /** What this model can tell: its rows that the reader has, the receiver's, the Android items. */
    public Set<SignalItem> items() { return items; }

    /** The model reads the HDMI receiver itself (colour format, depth, colorimetry, the 3D announcement). */
    public boolean hasReceiver() { return items.contains(SignalItem.HDMI_FORMAT); }

    /** One receiver report can stall this model's picture: nobody but a person at the panel asks on a timer. */
    public boolean costlyReceiver() { return costly; }

    /** The HDMI port on screen (1..n), 0 = the apps. Any thread, no vendor call. */
    public int port() { return Math.max(0, reader.hdmiPort()); }

    /** The last picture of the signal. Any thread; with no client nothing is known. */
    public Signal now() { return now; }

    // ------------------------------------------------------------------ clients on the state's thread

    /** {@code client} wants {@code need} from now on, until {@link #leave}. */
    void want(Object client, Need need) {
        clients.put(client, new Client(need, Long.MAX_VALUE));
        step();
    }

    void leave(Object client) {
        if (clients.remove(client) != null) step();
    }

    /** Runs whenever {@link #now} was published anew. */
    void watch(Runnable r) { listeners.add(r); }

    /** One picture with every item of {@code need} in it, as fresh as it says; at the latest after {@code waitMs}. */
    void ask(Need need, long waitMs, Consumer<Signal> cb) {
        waiters.add(new Waiter(need, host.now() + waitMs, cb));
        keepUntil = host.now() + KEEP_MS;
        step();
    }

    /** The vendor's event {@code type} with its text; over the apps an input's signal is not the one on screen. */
    void event(int type, String msg) {
        if (!awake || msg == null) return;
        String text = msg.trim();
        if (type == EVENT_SIGNAL && port() > 0 && (text.startsWith(STABLE) || text.startsWith(GONE))) {
            begin();
            if (holdUntil == 0) holdUntil = host.now() + HOLD_MS;
        } else if (type == EVENT_HDR) {
            for (SignalItem i : AFTER_RELOAD) unread(i);
        } else {
            return;
        }
        step();
    }

    /** The screen went off: nothing of before counts when it comes back. */
    void screenOff() {
        if (!awake) return;
        begin();
        step();
    }

    /**
     * The receiver looks at every input once, and nobody here waits for what it sees: the image's bridge writes that down for the problem report
     * (image/lumen_hdmirx.sh, ports.txt). Nothing on a model without a receiver and without an HDMI input on screen.
     */
    void lookAtInputs() {
        if (!hasReceiver()) return;
        receiver.look();
        keepUntil = host.now() + KEEP_MS;
        step();
    }

    // ------------------------------------------------------------------ clients on any other thread

    /** {@code client} wants {@code need} for {@link #LEASE_MS} more. */
    public void lease(Object client, Need need) {
        host.post(() -> {
            clients.put(client, new Client(need, host.now() + LEASE_MS));
            step();
        });
    }

    /**
     * For a client that comes back again and again: {@code need} is kept fresh as by {@link #lease}, and every answer has
     * all of it, for the signal on screen. The first one is read for it at once if need be; after that the answer is what
     * the shared reads know, so a client that asks every second costs no more than one that asks once. After {@code
     * waitMs} what is known by then. Never on the state's own thread.
     */
    public Signal follow(Object client, Need need, long waitMs) throws InterruptedException {
        return await(waitMs, cb -> {
            Client before = clients.put(client, new Client(need, host.now() + LEASE_MS));
            ask(before == null ? need : need.once(), waitMs, cb);
        }, this::now);
    }

    /** One picture that has everything {@code need} names, as {@link #ask}. Never on the state's own thread. */
    public Signal read(Need need, long waitMs) throws InterruptedException {
        return await(waitMs, cb -> ask(need, waitMs, cb), this::now);
    }

    /**
     * The receiver's report of the input on screen, at most {@code maxAge} old, whatever size it names (a 3D timing is
     * larger than its picture); null = no receiver on this model, no HDMI input on screen, or no answer. Never on the
     * state's own thread.
     */
    public HdmiRxInfo readReceiver(long maxAge, long waitMs) throws InterruptedException {
        if (!hasReceiver()) return null;
        return await(waitMs, cb -> {
            receiver.ask(maxAge, cb);
            keepUntil = host.now() + KEEP_MS;
            step();
        }, () -> null);
    }

    private <T> T await(long waitMs, Consumer<Consumer<T>> question, Supplier<T> late)
            throws InterruptedException {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<T> out = new AtomicReference<>();
        host.post(() -> question.accept(v -> {
            out.set(v);
            done.countDown();
        }));
        return host.await(done, waitMs) ? out.get() : late.get();
    }

    // ------------------------------------------------------------------ one step

    /** Looks at everything once; a client that asks from a callback gets another round. */
    private void step() {
        if (stepping) {
            more = true;
            return;
        }
        stepping = true;
        try {
            do {
                more = false;
                turn(host.now());
            } while (more);
        } finally {
            stepping = false;
        }
    }

    private void turn(long t) {
        clients.values().removeIf(c -> c.until <= t);
        if (clients.isEmpty() && waiters.isEmpty() && !receiver.awaited() && t >= keepUntil) {
            rest();
            return;
        }
        int port = port();
        if (!awake || port != known.port) source(port);
        for (SignalItem i : items) if (tried.containsKey(i) && every(i, true) == Need.NEVER) forget(i);
        if (reading != 0 && t - readAt >= READ_MS) take(asked, null, readAt, t);
        boolean ticks = nextTick <= t;                        // a step in between does not move the tick
        if (ticks && every(SignalItem.VIDEO, true) != Need.NEVER) film.playback(host.playback(), t);
        android(t);
        receiver();
        read(t);
        serve(t, publish(t));
        if (ticks) {
            nextTick = t + TICK_MS;
            host.later(tick, TICK_MS);
        }
    }

    /** Nobody wants to know: nothing is read, nothing is known. */
    private void rest() {
        if (!awake) return;
        awake = false;
        nextTick = 0;
        reading = 0;                                         // a late answer is for nobody; the next client begins anew
        holdUntil = 0;
        known = new SignalValues();
        receiver.reset();
        now = blank();
    }

    /** The first client, or another source on screen: nothing the old source told is shown for a moment longer. */
    private void source(int port) {
        begin();
        for (SignalItem i : SignalItem.values()) if (i.owner == SignalItem.Owner.PORT) forget(i);
        known.port = port;
        holdUntil = 0;
        awake = true;
    }

    /** A new signal: what the old one told is gone, the projector's own settings stay until they are read again. */
    private void begin() {
        generation++;
        reading = 0;
        for (SignalItem i : SignalItem.values()) {
            if (i.owner == SignalItem.Owner.SIGNAL) forget(i);
            else unread(i);
        }
        budget.forgive(host.now());
    }

    /** {@code i} is not known. */
    private void forget(SignalItem i) {
        known.take(i, BLANK);
        unread(i);
        if (i == SignalItem.VIDEO) film.reset();
        if (i == SignalItem.HDMI_INFO) noRate();
    }

    private void noRate() {
        steady = new SteadyRate();
        rate = Rate.NONE;
    }

    /** {@code i} counts as not read: whoever needs it gets a new read, the last value stays until then. */
    private void unread(SignalItem i) {
        tried.remove(i);
        answered.remove(i);
        budget.forget(i);
    }

    /** How often {@code i} is wanted now; {@code waiting}: who waits for an answer counts too. */
    private long every(SignalItem i, boolean waiting) {
        if (!items.contains(i)) return Need.NEVER;
        long ms = Need.NEVER;
        for (Client c : clients.values()) ms = shorter(ms, c.need.every(i, known.port > 0));
        if (waiting) for (Waiter w : waiters) ms = shorter(ms, w.need.every(i, known.port > 0));
        return ms;
    }

    private static long shorter(long a, long b) { return a == Need.NEVER ? b : b == Need.NEVER ? a : Math.min(a, b); }

    // ------------------------------------------------------------------ reads

    private void read(long t) {
        if (reading != 0) return;
        List<SignalItem> due = new ArrayList<>();
        for (SignalItem i : SignalItem.HAL) {
            boolean now = FIRST.contains(i) && !tried.containsKey(i) && every(i, false) != Need.NEVER;
            for (Waiter w : waiters) now |= lacks(w, i, t);
            if (now) due.add(i);
        }
        if (due.isEmpty()) due = budget.due(t, i -> every(i, false), reader::calls);
        if (due.isEmpty()) return;
        for (SignalItem i : due) budget.book(i, reader.calls(i), t);
        final long id = reading = ++reads;
        final int port = known.port;
        final List<SignalItem> what = asked = due;
        readAt = t;
        reader.read(due, port, v -> {
            if (id != reading) return;                       // another signal, another opening, or given up
            if (port() == port) take(what, v, t, host.now());
            else reading = 0;                                // the source changed since: the step sees it
            step();
        });
    }

    /** {@code w} waits for {@code i}: it was not tried for this signal, or longer ago than {@code w} allows. */
    private boolean lacks(Waiter w, SignalItem i, long t) {
        long ms = items.contains(i) ? w.need.every(i, known.port > 0) : Need.NEVER;
        if (ms == Need.NEVER) return false;
        Long at = tried.get(i);
        return at == null || (ms != Need.ONCE && t - at > ms);
    }

    /** The answer {@code v} to {@code what}, asked at {@code askedAt}. None at all (null): the vendor tells nothing any more. */
    private void take(List<SignalItem> what, SignalValues v, long askedAt, long t) {
        reading = 0;
        Set<SignalItem> got = EnumSet.copyOf(what);
        if (v == null) {
            for (SignalItem i : SignalItem.HAL) unknown(i);
            film.failed();
            noRate();
            v = new SignalValues();
            for (SignalItem i : got) v.failed(i);
        }
        for (SignalItem i : v.also()) {
            if (every(i, true) == Need.NEVER) continue;
            got.add(i);
            budget.book(i, 0, askedAt);
        }
        if (got.contains(SignalItem.HDMI_INFO) && !v.hasFailed(SignalItem.HDMI_INFO) && answered.containsKey(SignalItem.HDMI_INFO) && other(v)) {
            generation++;                                    // no event said so, but this is another signal
            for (SignalItem i : SignalItem.values()) if (i.owner == SignalItem.Owner.SIGNAL && !got.contains(i)) forget(i);
        }
        for (SignalItem i : got) answer(i, v, t);
        if (got.contains(SignalItem.HDMI_INFO)) {
            if (answered.containsKey(SignalItem.HDMI_INFO)) rate = steady.next(known.width, known.height, known.rate, Boolean.TRUE.equals(known.vrr));
            else noRate();
            if (steady.pending()) soon(SignalItem.HDMI_INFO, t);
        }
        if (got.contains(SignalItem.VIDEO)) {
            if (answered.containsKey(SignalItem.VIDEO)) film.read(known.videoRate.milli, FilmSize.of(known.videoWidth, known.videoHeight), askedAt, t);
            else film.failed();
            if (film.pending()) soon(SignalItem.VIDEO, t);
        }
    }

    /** {@code i} was tried at {@code t}: {@code v} tells it, or its call failed. */
    private void answer(SignalItem i, SignalValues v, long t) {
        tried.put(i, t);
        if (v.hasFailed(i)) {
            unknown(i);
        } else {
            known.take(i, v);
            answered.put(i, t);
        }
    }

    /** The vendor does not tell {@code i} any more. */
    private void unknown(SignalItem i) {
        known.take(i, BLANK);
        answered.remove(i);
    }

    private void soon(SignalItem i, long t) { budget.soon(i, t, SteadyRate.CONFIRM_MS, every(i, true)); }

    private boolean other(SignalValues v) {
        return v.width != known.width || v.height != known.height || !Objects.equals(v.interlaced, known.interlaced);
    }

    private void android(long t) {
        Set<SignalItem> due = EnumSet.noneOf(SignalItem.class);
        for (SignalItem i : items) {
            long ms = i.by == SignalItem.By.ANDROID ? every(i, true) : Need.NEVER;
            if (ms != Need.NEVER && (!tried.containsKey(i) || t - tried.get(i) >= ms)) due.add(i);
        }
        if (due.isEmpty()) return;
        SignalValues v = new SignalValues();
        host.android(due, v);
        for (SignalItem i : due) answer(i, v, t);
    }

    // ------------------------------------------------------------------ the receiver

    private void receiver() {
        if (!hasReceiver()) return;
        boolean input = known.width > 0 && known.height > 0 && known.rate.known();
        receiver.signal(known.port <= 0 ? null : known.port + ":" + generation + (!input ? "" : ":" + known.width + "x"
                + known.height + "/" + known.interlaced + "@" + rate.milli + "/" + known.hdrType),
                SignalItems.port(ports, known.port));
        receiver.step(input ? every(SignalItem.HDMI_FORMAT, false) : Need.NEVER, this::step);
    }

    // ------------------------------------------------------------------ what everybody sees

    /** False while the old picture is held. */
    private boolean publish(long t) {
        if (t < holdUntil && !tried.containsKey(SignalItem.HDMI_INFO) && every(SignalItem.HDMI_INFO, true) != Need.NEVER) {
            return false;
        }
        holdUntil = 0;
        Long panelAt = answered.get(SignalItem.PANEL);
        Signal was = now;
        now = new Signal(generation, known, rate, steady.vrrMoving(), film.size(t), Rate.milli(film.rate(t)),
                panelAt != null && t - panelAt <= PANEL_MS ? known.panelRate : Rate.NONE,
                receiver.shown(known.width, known.height), answered.keySet());
        if (now.hasInput() && (was.width != now.width || was.height != now.height || !was.rate.equals(now.rate))) {
            host.log("HDMI " + now.port + ": " + now.width + "x" + now.height + " " + now.rate + ", signal " + generation);
        }
        for (Runnable r : listeners) r.run();
        return true;
    }

    /** {@code published}: what everybody sees is this signal's, so who waited can have it. */
    private void serve(long t, boolean published) {
        List<Waiter> done = new ArrayList<>();
        for (Waiter w : waiters) {
            boolean lacks = !published;
            for (SignalItem i : items) lacks |= i.by != SignalItem.By.BRIDGE && lacks(w, i, t);
            if (!lacks || t >= w.until) done.add(w);
        }
        waiters.removeAll(done);
        for (Waiter w : done) w.cb.accept(now);
    }

    private static Signal blank() {
        return new Signal(0, new SignalValues(), Rate.NONE, false, null, Rate.NONE, Rate.NONE, null, Collections.emptySet());
    }
}
