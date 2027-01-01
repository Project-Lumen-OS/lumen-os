// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d;

import java.util.ArrayList;
import java.util.List;
import java.util.PriorityQueue;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;

/**
 * A projector for the engine, with time that goes by only when the test or the engine lets it: init with the vendor's Bluetooth service, Android's Bluetooth, the screen, and a chip that has lost
 * its program when it starts anew. {@link #did} has in its order what was done to the projector.
 */
final class World implements Host, Chip {
    static final String SERVICE = "vendor.bluetooth-x";
    static final int INIT = 412;

    private record Event(long at, long number, Runnable what) implements Comparable<Event> {
        @Override public int compareTo(Event o) { return at != o.at ? Long.compare(at, o.at) : Long.compare(number, o.number); }
    }

    final List<String> did = new ArrayList<>(), said = new ArrayList<>();
    final List<Glasses.Look> looks = new ArrayList<>();
    private final PriorityQueue<Event> events = new PriorityQueue<>();
    private long now = 7_000_000_000_000L, number;
    final Life life = new Life(this, this, said::add, looks::add);

    // ---- the vendor and Android
    private int vendorNumber;
    private boolean vendorLives = true, on = true;
    /** Who has the name: the vendor's service, a link of ours, or nobody. */
    private Object holder = "vendor";
    private At androidAt;
    boolean wanted = true, comesBack = true, bluetoothComes = true, frozen = true, markKept = true;
    String service = SERVICE, mark = "";
    int caller = INIT;
    /** What goes wrong in a way that nobody has thought of. */
    RuntimeException standThrows, lookThrows, bluetoothThrows;

    // ---- the chip
    Program program = Program.STOCK;
    boolean keeps = true, answers = true;
    int keepStatus, broadcastStatus;
    boolean sends;
    final List<byte[]> heard = new ArrayList<>();
    double hertz = 120;
    /** The screen shows nothing. */
    boolean dark;
    /** So long the chip takes to answer the next command that starts or ends the broadcast. */
    long slowUs;
    /** What happens as soon as the program is in the chip. */
    Runnable loaded = () -> {};

    // ---- the sleep
    boolean awake = true;
    private final List<Long> upUntil = new ArrayList<>();
    /** Bluetooth was started anew while the projector could have fallen asleep. */
    boolean risky;

    // ------------------------------------------------------------------ time

    void in(long us, Runnable what) { events.add(new Event(now + us * 1_000, number++, what)); }

    @Override public long now() { return now; }

    private void until(long end) {
        while (!events.isEmpty() && events.peek().at <= end) {
            Event e = events.poll();
            now = Math.max(now, e.at);
            e.what.run();
        }
        now = Math.max(now, end);
    }

    @Override public void sleep(long ms) { until(now + ms * 1_000_000); }

    /** Lets time go by, and the engine do its work in it: when it wants to, and when somebody wakes it. */
    void go(long ms) { go(ms, () -> false); }

    /** The same, but not longer than until {@code there}. */
    boolean go(long ms, BooleanSupplier there) {
        try {
            for (long end = now + ms * 1_000_000; now < end && !there.getAsBoolean(); ) {
                long wait = life.turn(), to = wait == 0 ? end : Math.min(end, now + wait * 1_000_000);
                while (now < to && !life.woken() && !there.getAsBoolean()) until(Math.min(to, now + 5_000_000));
            }
        } catch (InterruptedException never) {
            throw new AssertionError(never);
        }
        return there.getAsBoolean();
    }

    /** Until the glasses have come to {@code state}. */
    boolean comes(Glasses.State state, long ms) { return go(ms, () -> life.look().state() == state); }

    private final class Going implements Work {
        boolean ends;

        @Override public void close() { ends = true; }
    }

    @Override public Work every(String thread, long ms, Runnable step) {
        Going g = new Going();
        Runnable[] next = new Runnable[1];
        next[0] = () -> {
            if (g.ends) return;
            step.run();
            in(ms * 1_000 + 100, next[0]);
        };
        in(0, next[0]);
        return g;
    }

    int screens;

    @Override public Work beat(LongConsumer vsync) {
        screens++;
        Going g = new Going();
        Runnable[] next = new Runnable[1];
        next[0] = () -> {
            if (g.ends) return;
            if (!dark) vsync.accept(now);
            in(Math.round(1e6 / hertz), next[0]);
        };
        in(0, next[0]);
        return g;
    }

    @Override public void run(String thread, Runnable life) {}

    // ------------------------------------------------------------------ the sleep

    @Override public boolean awake() { return awake; }

    @Override public Work stayUp(long ms) {
        Long end = now + ms * 1_000_000;
        upUntil.add(end);
        return () -> upUntil.remove(end);
    }

    /** Somebody keeps the projector from falling asleep. */
    boolean held() { return upUntil.stream().anyMatch(end -> end > now); }

    // ------------------------------------------------------------------ init and the vendor

    @Override public Link link() { return holder instanceof String && vendorLives && frozen ? new At() : null; }

    @Override public String service() { return service; }

    @Override public int process(String name) { return name.equals(service) ? INIT : 0; }

    void vendorDies(boolean initBringsIt) {
        vendorLives = false;
        vendorNumber++;
        if (holder instanceof String) holder = null;
        if (androidAt != null) in(100, androidAt::changed);
        if (initBringsIt) in(900_000, this::vendorStands);
    }

    private void vendorStands() {
        vendorLives = true;
        holder = "vendor";
    }

    @Override public void restart(String name) {
        did.add("restart " + name);
        vendorLives = false;
        vendorNumber++;
        if (comesBack) in(900_000, this::vendorStands);
    }

    @Override public String mark() { return mark; }

    @Override public boolean mark(String name) {
        did.add("mark " + name);
        if (markKept) mark = name;
        return mark.equals(name);
    }

    /** The app has died with all that it had: its service is gone, and Android's Bluetooth waits for the name. */
    static World after(World dead) {
        World w = new World();
        w.mark = dead.mark;
        w.program = dead.program;
        w.holder = dead.holder instanceof String ? dead.holder : null;
        if (w.holder != null) return w;
        // it notices only after two seconds that its service has gone
        w.in(2_000_000, () -> {
            if (w.started) return;
            w.on = false;
            w.in(1_000_000, () -> w.waits = w.returns && !w.started);
        });
        return w;
    }

    // ------------------------------------------------------------------ Android's Bluetooth

    /** It was on and looks for the service by itself. */
    private boolean waits;
    /** It was started anew from outside. */
    private boolean started;
    /** After a fall Android starts it again. */
    boolean returns = true;

    @Override public boolean bluetoothOn() {
        if (waits && holder != null) {
            waits = false;
            on = true;
        }
        return on;
    }

    @Override public boolean bluetoothWanted() { return wanted; }

    void userSwitches(boolean to) {
        wanted = to;
        if (to) comes();
        else goes();
    }

    private void goes() {
        on = waits = false;
        At a = androidAt;
        androidAt = null;
        if (a != null) a.leaves();
    }

    private void comes() {
        on = true;
        if (holder instanceof At a) {
            androidAt = a;
            a.comes();
        } else sends = false;                                    // Android resets the chip
    }

    /** It ends itself and is there again after a second. */
    void bluetoothFalls() {
        goes();
        if (returns) in(1_000_000, this::comes);
    }

    @Override public boolean restartBluetooth() {
        did.add("bluetooth");
        started = true;
        risky |= !held();
        if (bluetoothThrows != null) throw bluetoothThrows;
        goes();
        sleep(2_000);
        if (bluetoothComes && holder != null) comes();
        else return false;
        sleep(500);
        return true;
    }

    /** Whether the remote works: Android's Bluetooth is at a service that lives. */
    boolean remote() { return bluetoothOn() && vendorLives && (androidAt == null ? holder instanceof String : androidAt.alive()); }

    boolean vendorHasItsPlace() { return vendorLives && holder instanceof String && androidAt == null; }

    /** The place that the engine has. */
    private final class At extends Link {
        private final int vendor = vendorNumber;
        private boolean open;

        At() {
            super(new Pipe.Out() {
                @Override public long now() { return World.this.now(); }

                @Override public void run(Runnable job) { in(50, job); }

                @Override public void later(long ms, Runnable job) { in(ms * 1_000, job); }
            });
        }

        @Override void stand() {
            did.add("stand");
            if (standThrows != null) throw standThrows;
            holder = this;
        }

        @Override boolean holds() { return holder == this; }

        @Override boolean give() {
            did.add("give");
            if (!alive()) return false;
            holder = "vendor";
            return true;
        }

        @Override boolean alive() { return vendorLives && vendor == vendorNumber; }

        @Override boolean open() { return open; }

        @Override int caller() { return open ? World.this.caller : 0; }

        @Override void end() {}

        void comes() {
            open = true;
            changed();
            in(300_000, () -> { if (open) pipe.fromAndroid(Display.command(Pipe.RESET, new byte[0])); });
        }

        void leaves() {
            open = false;
            pipe.clear();
            changed();
        }

        @Override void toChip(byte[] c) { if (open && alive()) World.this.hears(c, this); }

        @Override void toAndroid(byte[] event) {}
    }

    /** Android asks something of the chip. */
    void android(int code, byte... parameters) { androidAt.pipe.fromAndroid(Display.command(code, parameters)); }

    // ------------------------------------------------------------------ the chip

    void chipRestarts() {
        sends = false;
        program = Program.STOCK;
    }

    private void hears(byte[] c, At from) {
        int code = Pipe.code16(c, 0);
        if (!answers || program == Program.NO_CHIP) return;
        heard.add(c);
        boolean there = program == Program.THERE;
        int status = switch (code) {
            case Display.KEEP_ADDRESS -> there ? keepStatus : 0x1f;
            case Display.BROADCAST -> there ? broadcastStatus : 0x0c;
            case Display.TRAIN_START -> sends ? 0 : 0x0c;
            default -> 0;
        };
        if (code == Pipe.RESET) sends = false;
        if (code == Display.BROADCAST && status == 0) sends = c[3] == 1;
        long ticks = (long) Math.floor(clockUs(now / 1000.0) / 312.5) & (1L << 28) - 1;
        byte[] e = {0x0e, 12, 1, (byte) code, (byte) (code >> 8), (byte) status, 0, 0, (byte) ticks, (byte) (ticks >> 8), (byte) (ticks >> 16), (byte) (ticks >> 24), 0, 0};
        long us = code == Display.BROADCAST && slowUs > 0 ? slowUs : 700;
        if (code == Display.BROADCAST) slowUs = 0;
        in(us, () -> { if (from.open) from.pipe.fromChip(e); });
    }

    /** What the clock of the chip says at a moment of ours. */
    static double clockUs(double us) { return us * (1 - 8e-6) + 1.25e9; }

    @Override public Program look() {
        did.add("look");
        if (lookThrows != null) throw lookThrows;
        return program;
    }

    @Override public Program load() {
        did.add("load");
        if (program == Program.STOCK) program = keeps ? Program.THERE : Program.STOCK;
        loaded.run();
        return program == Program.STOCK ? Program.NOT_TAKEN : program;
    }

    @Override public boolean sends() { return sends; }

    @Override public String words() { return "the chip"; }

    List<Integer> codes() { return heard.stream().map(c -> Pipe.code16(c, 0)).toList(); }

    byte[] last(int code) { return heard.stream().filter(c -> Pipe.code16(c, 0) == code).reduce((a, b) -> b).orElseThrow(); }

    /** What was done since the last time, without the looks at the chip. */
    List<String> steps() {
        List<String> steps = did.stream().filter(s -> !s.equals("look")).toList();
        did.clear();
        return steps;
    }
}
