// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.signal;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;

/**
 * A projector for the tests of the signal: its clock and main thread (virtual time), the vendor behind the reader and the
 * HDMI receiver behind the image's bridge. The tests set what the vendor would say ({@link #unit}, {@link #port},
 * {@link #report}) and look at what was asked ({@link #calls}, {@link #dumps}). Used by lumen-core's tests too.
 */
public final class Sim implements SignalState.Host, SignalReader, ReceiverReport.Bridge {
    /** The image's script answers "busy" within this of its last dump (image/lumen_hdmirx.sh MIN_GAP_CS). */
    static final long BRIDGE_GAP_MS = 900;

    /** More than the state does at one moment, more than it asks of a vendor in the longest test: it would never come to rest. */
    private static final int TURNS = 10_000, CALLS = 2_000;

    /** One vendor call. */
    public static final class Call {
        public final long at;
        public final SignalItem item;
        /** the reads of one task have one number */
        public final int task;

        Call(long at, SignalItem item, int task) {
            this.at = at;
            this.item = item;
            this.task = task;
        }

        @Override public String toString() { return item + "@" + at; }
    }

    private static final class Task implements Comparable<Task> {
        final long at, seq;
        final Runnable r;

        Task(long at, long seq, Runnable r) {
            this.at = at;
            this.seq = seq;
            this.r = r;
        }

        @Override public int compareTo(Task o) { return at != o.at ? Long.compare(at, o.at) : Long.compare(seq, o.seq); }
    }

    public final SignalState state;
    /** what the vendor says now, and the input on screen */
    public SignalValues unit = new SignalValues();
    public int port = 1;
    /** calls that throw, a HAL that is gone (null), a vendor thread that hangs (no answer) */
    public final Set<SignalItem> refused = EnumSet.noneOf(SignalItem.class);
    public boolean dead, hangs;
    /** what the timing tells besides itself, and items that cost more than a call */
    public final Set<SignalItem> also = EnumSet.noneOf(SignalItem.class);
    public final Map<SignalItem, Integer> cost = new EnumMap<>(SignalItem.class);
    public long halMs = 10, bridgeMs = 300;
    /** the film in front, null = none */
    public String film;
    /** the receiver's report now, null = the bridge has none; when it was asked and when it dumped */
    public HdmiRxInfo report;
    public final List<Long> asks = new ArrayList<>(), dumps = new ArrayList<>();
    /** the ports that a dump of the receiver was to write down as silent */
    public final List<Integer> silent = new ArrayList<>();
    public final List<Call> calls = new ArrayList<>();
    /** Android's display mode now, when Android was asked for it, and the lines of the log */
    public Rate screen = Rate.centi(6000, 0);
    public final List<Long> looks = new ArrayList<>();
    public final List<String> log = new ArrayList<>();
    /** a call from another thread runs the projector this long before it returns */
    public long waits = 2_000;

    private final PriorityQueue<Task> queue = new PriorityQueue<>();
    private long now = 10_000, seq, lastDump = -BRIDGE_GAP_MS;
    private int tasks, turns;
    private boolean running;

    /** A model with the rows of {@code tsv} (signal.tsv) and a reader that has every HAL item. */
    public Sim(String tsv) {
        state = new SignalState(this, tsv, this, this);
    }

    /** A model that has every item and the receiver at HDMI 1 = 2, HDMI 2 = 0. */
    static Sim full() { return new Sim(rows(EnumSet.allOf(SignalItem.class), "ports=1:2,2:0")); }

    static String rows(Set<SignalItem> items, String receiver) {
        StringBuilder b = new StringBuilder();
        for (SignalItem i : items) if (i.by != SignalItem.By.ANDROID) b.append(i.token).append('\t').append(i.by == SignalItem.By.BRIDGE ? receiver : "x").append("\tn\n");
        return b.toString();
    }

    /** The vendor's timing: {@code centi} in 1/100 Hz. */
    public Sim input(int w, int h, int centi) {
        unit.width = w;
        unit.height = h;
        unit.rate = Rate.centi(centi, Rate.TENTH_HZ);
        return this;
    }

    /** The receiver on MStar port {@code port}. */
    public static HdmiRxInfo report(int port, int w, int h, String format, int depth) {
        HdmiRxInfo i = new HdmiRxInfo();
        i.port = port; i.width = w; i.height = h; i.format = format; i.depth = depth;
        i.colorimetry = HdmiRxInfo.BT709; i.quant = HdmiRxInfo.FULL;
        return i;
    }

    public void run(long ms) {
        long end = now + ms;
        while (!queue.isEmpty() && queue.peek().at <= end) {
            Task t = queue.poll();
            now = Math.max(now, t.at);
            turns = 0;
            t.r.run();
        }
        now = end;
    }

    private void at(long when, Runnable r) { queue.add(new Task(when, ++seq, r)); }

    /** The calls since {@code from}, how many per second at the most, and what a whole second-long window saw. */
    int cost(long from) {
        int n = 0;
        for (Call c : calls) if (c.at >= from) n += calls(c.item);
        return n;
    }

    List<SignalItem> read(long from) {
        List<SignalItem> out = new ArrayList<>();
        for (Call c : calls) if (c.at >= from) out.add(c.item);
        return out;
    }

    // ---- the state's surroundings

    @Override public long now() {
        if (++turns > TURNS) throw new AssertionError("the state finds no end at " + now);
        return now;
    }

    @Override public void post(Runnable r) {
        at(now, r);
        if (running) return;
        running = true;                                      // another thread waits for the answer: time goes on
        try {
            run(waits);
        } finally {
            running = false;
        }
    }

    @Override public void later(Runnable r, long ms) {
        queue.removeIf(t -> t.r == r);
        at(now + ms, r);
    }

    /** The time of the wait has passed in {@link #post} already: no test sits out a real second for an answer that does not come. */
    @Override public boolean await(CountDownLatch done, long ms) { return done.getCount() == 0; }

    /** Nothing is to come any more: no timer, no answer. */
    boolean idle() { return queue.isEmpty(); }

    @Override public String playback() { return film; }

    @Override public void android(Set<SignalItem> items, SignalValues to) {
        if (items.contains(SignalItem.SCREEN)) looks.add(now);
        for (SignalItem i : items) if (refused.contains(i)) to.failed(i);
        to.audioOut = SignalFormat.OUT_SPEAKER;
        if (refused.contains(SignalItem.SCREEN)) return;
        to.screenWidth = 1920;
        to.screenHeight = 1080;
        to.screenRate = screen;
    }

    @Override public void log(String line) { log.add(line); }

    // ---- the vendor

    @Override public Set<SignalItem> items() {
        Set<SignalItem> all = EnumSet.noneOf(SignalItem.class);
        for (SignalItem i : SignalItem.values()) if (i.by == SignalItem.By.HAL) all.add(i);        // no reader has the receiver: it is the image's
        return all;
    }

    @Override public int hdmiPort() { return port; }

    @Override public int calls(SignalItem i) { return cost.getOrDefault(i, SignalReader.super.calls(i)); }

    @Override public void read(List<SignalItem> items, int port, Consumer<SignalValues> cb) {
        if (calls.size() > CALLS) throw new AssertionError("the vendor is asked without end");
        tasks++;
        for (SignalItem i : items) calls.add(new Call(now, i, tasks));
        if (hangs) return;
        SignalValues v = dead ? null : new SignalValues();
        if (v != null) {
            for (SignalItem i : items) {
                if (refused.contains(i)) v.failed(i);
                else v.take(i, unit);
            }
            if (items.contains(SignalItem.HDMI_INFO) && !refused.contains(SignalItem.HDMI_INFO)) {
                for (SignalItem i : also) {
                    v.take(i, unit);
                    v.also(i);
                }
            }
        }
        at(now + halMs, () -> cb.accept(v));
    }

    // ---- the receiver

    @Override public void ask(int silent, Consumer<ReceiverReport.Answer> cb) {
        asks.add(now);
        if (now - lastDump < BRIDGE_GAP_MS) {
            at(now + 40, () -> cb.accept(ReceiverReport.Answer.BUSY));
            return;
        }
        lastDump = now;
        dumps.add(now);
        if (silent != ReceiverReport.NO_PORT) this.silent.add(silent);
        HdmiRxInfo r = report;
        at(now + bridgeMs, () -> cb.accept(ReceiverReport.Answer.of(r)));
    }

    /** Somebody outside this process asks the receiver (another reader of the image's bridge). */
    void foreignDump() { lastDump = now; }
}
