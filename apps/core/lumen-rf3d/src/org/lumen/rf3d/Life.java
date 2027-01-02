// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * The life of the glasses on one slow thread: it takes what is wanted, looks whether the chip, the vendor and Android's Bluetooth are still there, and gives everything back. Others only leave
 * word ({@link #want}, the chip, the link) and wake it. Whatever goes wrong on the way ends in {@link #back}, so nobody is left with half of it and the remote of the projector always gets its
 * Bluetooth again. Plain Java.
 */
final class Life implements Glasses {
    private static final long MS = 1_000_000;
    /** How often it looks at the chip and the place while it has them, and for a chip or a Bluetooth that is not there. */
    private static final long WATCH_MS = 5_000;
    /** How often it looks while something has to come. */
    private static final long SOON_MS = 250;
    /** Android's Bluetooth finds the service and resets the chip, or the vendor's service comes back. */
    private static final long COMES_MS = 15_000;
    /** Android has settled after it has started. */
    private static final long SETTLE_MS = 2_000;
    /** A chip, or a Bluetooth, that is away so long does not only start anew. */
    private static final long AWAY_MS = 30_000;
    /** The vendor's service, the chip or Android's Bluetooth may fail so often in {@link #SPAN_MS}. After that it is our fault, and the user keeps his Bluetooth without the glasses. */
    private static final int OFTEN = 3;
    private static final long SPAN_MS = 600_000;
    /** After a start of Android's Bluetooth that failed: it costs the remote each time. */
    private static final long BLUETOOTH_AGAIN_MS = 60_000;
    private static final long MEND_MS = 30_000, MEND_LONGEST_MS = 300_000;
    private static final long WORDS_MS = 60_000;
    /** One that has lost its service says for some seconds that it is on, and then ends itself. */
    private static final long DIES_MS = 8_000;
    /** So long the projector is kept awake at the most: for a restart of Bluetooth with all that can go wrong in it, and for the end of a broadcast. */
    private static final long UP_MS = 180_000, HUSH_MS = 2_000;

    /** Here it does not go on. What is taken goes back. */
    private static final class Stop extends Exception {
        /** Null: nobody wants it any more. */
        final Look look;
        /** 0: not before somebody has let go and asks anew. */
        final long againMs;

        Stop(Look look, long againMs, String why) {
            super(why, null, false, false);
            this.look = look;
            this.againMs = againMs;
        }

        Stop(Fault fault, String why) { this(new Look(State.FAILED, fault), 0, why); }
    }

    private static final Look STARTING = new Look(State.STARTING, null), READY = new Look(State.READY, null), ON = new Look(State.ON, null), NO_CHIP = new Look(State.FAILED, Fault.NO_CHIP),
            NO_BLUETOOTH = new Look(State.FAILED, Fault.BLUETOOTH);

    private final Host host;
    private final Chip chip;
    private final Consumer<String> say;
    private final Consumer<Look> heard;

    // ---- what others say, under the lock. Nothing that waits is ever done under it
    private final Object lock = new Object();
    private Wish wish = Wish.NOTHING;
    private Look look = Look.OFF;
    private boolean forget, mending, woken, runs;
    private volatile boolean quiet, refused, unheard;

    // ---- only the slow thread. The two that quiet() needs are volatile
    private Look told = Look.OFF;
    /** It has ended, until somebody lets go. */
    private boolean ended;
    private long againAt, mendAt, mendMs = MEND_MS;
    private volatile Link link;
    private volatile Broadcast broadcast;
    private Display display;
    private String service = "";
    /** Our mark is set. */
    private boolean marked;
    /** Android's Bluetooth is with us, or may be: it has to start anew before we go. */
    private boolean ours;
    /** It was not brought back from us, so what it says of itself counts for nothing. */
    private boolean stray;
    /** The vendor's service calls from the process that init has under this name, so init can bring it back. */
    private boolean sure;
    private Frames frames;
    private Host.Work beat;
    private long watchAt, wordsAt, keptBy, settledAt, closedAt, goneAt;
    private int untaken;
    /** Android's Bluetooth was with us at the last look. */
    private boolean opened;
    private final Deque<Long> deaths = new ArrayDeque<>(), loads = new ArrayDeque<>(), strays = new ArrayDeque<>(), falls = new ArrayDeque<>();
    /** Keeps the projector awake, null while nothing is under way that a sleep must not cut in two. */
    private Host.Work up;

    Life(Host host, Chip chip, Consumer<String> say, Consumer<Look> heard) {
        this.host = host;
        this.chip = chip;
        this.say = say;
        this.heard = heard;
    }

    // ------------------------------------------------------------------ what the app says

    @Override public void want(Wish w) {
        Objects.requireNonNull(w);
        boolean ends;
        synchronized (lock) {
            ends = wish.broadcast() && !w.broadcast();
            if (!w.place()) forget = true;
            else if (!wish.equals(w) && switch (look.state()) {
                case OFF -> true;
                case READY -> w.broadcast();
                case OTHER_FIRMWARE, FAILED -> forget;
                case STARTING, ON -> false;
            }) look = STARTING;
            wish = w;
        }
        if (ends) host.stayUp(HUSH_MS);                          // mostly the screen has gone dark, and the chip has to hear of it before the projector sleeps
        wake();
    }

    @Override public Look look() { synchronized (lock) { return look; } }

    @Override public void repair() {
        if (host.mark().isEmpty()) return;
        synchronized (lock) { mending = true; }
        wake();
    }

    @Override public void quiet(long ms) {
        quiet = true;
        Broadcast b = broadcast;
        Link l = link;
        if (b == null || l == null) return;
        b.close();
        try {
            waitFor(ms, l.pipe::idle);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ------------------------------------------------------------------ the thread

    private void wake() {
        synchronized (lock) {
            woken = true;
            lock.notifyAll();
            if (runs) return;
            runs = true;
        }
        host.run("rf3d", this::live);
    }

    private void live() {
        try {
            while (true) {
                long ms = turn();
                synchronized (lock) { if (!woken()) lock.wait(ms); }
            }
        } catch (InterruptedException e) {
            say.accept("the engine was told to end");
        }
    }

    /** Whether somebody has said something since the last time. */
    boolean woken() {
        synchronized (lock) {
            boolean was = woken;
            woken = false;
            return was;
        }
    }

    /** Does what is due. So many ms may go by until the next time, 0: until somebody says something. */
    long turn() throws InterruptedException {
        if (quiet) return 0;
        synchronized (lock) {
            if (forget) {
                forget = ended = false;
                againAt = 0;
                deaths.clear();
                loads.clear();
                strays.clear();
                falls.clear();
            }
        }
        try {
            return step();
        } catch (Stop s) {
            back(s);
        } catch (InterruptedException e) {
            throw e;
        } catch (Exception e) {
            back(new Stop(Fault.SERVICE, "broken off: " + e));
        } finally {
            if (up != null) up.close();
            up = null;
        }
        return SOON_MS;
    }

    /** Until the end of this turn. Bluetooth is off meanwhile, and a projector that sleeps without it does not hear its remote. */
    private void stayUp() { if (up == null) up = host.stayUp(UP_MS); }

    private long step() throws Exception {
        show(look());                                            // want() has set it, and nobody has heard of it yet
        if (mending() && host.now() >= mendAt) mend();
        if (link != null) {
            if (!wish().place()) {
                if (host.awake() || !link.alive() || !link.open()) throw unwanted();
                silence();
                return WATCH_MS;                                 // the remote works, and has to wake the projector first
            }
            return care();
        }
        if (!wish().place()) show(Look.OFF);
        else if (!ended && !mending()) {
            if (!host.awake()) return WATCH_MS;
            if (host.now() >= againAt) take();
            return link != null ? SOON_MS : Math.max(1, (againAt - host.now()) / MS);
        }
        return mending() ? Math.max(1, (mendAt - host.now()) / MS) : 0;
    }

    private Wish wish() { synchronized (lock) { return wish; } }

    private boolean mending() { synchronized (lock) { return mending; } }

    /** Nobody wants the place any more, or the projector goes down. */
    private boolean leaves() { return quiet || !wish().place(); }

    private static Stop unwanted() { return new Stop(null, 0, "nobody wants it any more"); }

    private void show(Look l) {
        synchronized (lock) {
            look = l.state() == State.OFF && wish.place() && !ended ? STARTING : l;
            l = look;
        }
        if (l.equals(told)) return;
        told = l;
        say.accept(l.fault() == null ? l.state().name() : l.state() + " " + l.fault());
        try {
            heard.accept(l);
        } catch (RuntimeException e) {
            say.accept("whoever listens: " + e);                 // no reason to take the glasses away
        }
    }

    private void waitFor(long ms) throws InterruptedException { waitFor(ms, () -> false); }

    /** False: it did not come in time. */
    private boolean waitFor(long ms, BooleanSupplier comes) throws InterruptedException {
        long end = host.now() + ms * MS;
        while (!comes.getAsBoolean()) {
            long left = end - host.now();
            if (left <= 0) return false;
            host.sleep(Math.min(100, Math.max(1, left / MS)));
        }
        return true;
    }

    /** As {@link #waitFor}, but it ends at once when nobody wants the place any more. */
    private boolean comes(long ms, BooleanSupplier comes) throws InterruptedException, Stop {
        boolean there = waitFor(ms, () -> leaves() || comes.getAsBoolean());
        if (leaves()) throw unwanted();
        return there;
    }

    /** Whether it has happened more than {@link #OFTEN} times lately, with this time. */
    private boolean tooOften(Deque<Long> times) {
        long now = host.now();
        times.addLast(now);
        while (now - times.peekFirst() > SPAN_MS * MS) times.removeFirst();
        return times.size() > OFTEN;
    }

    // ------------------------------------------------------------------ taking

    /** Up to the program in the chip nothing of the projector has changed. False: the screen has gone dark, and it waits for the wake. */
    private boolean take() throws Exception {
        show(look());                                            // want() may have set it since this turn has begun
        // after an earlier Core that died Android's Bluetooth is still on its way, and our own restart does for both
        if (!(mending() ? host.bluetoothWanted() : host.bluetoothOn())) throw new Stop(NO_BLUETOOTH, WATCH_MS, "Bluetooth is off");
        Chip.Program p = chip.look();
        programOr(p);
        show(STARTING);
        String name = host.service();
        if (name == null) throw new Stop(Fault.SERVICE, "no certain name of the vendor's Bluetooth service");
        stayUp();
        if (p == Chip.Program.STOCK) comes(SETTLE_MS, () -> false);      // it may have started just now, and its driver still be busy with it
        p = chip.load();
        if (p == Chip.Program.NOT_TAKEN) {
            waitFor(SETTLE_MS);
            p = chip.load();
        }
        programOr(p);
        if (leaves()) throw unwanted();
        if (!host.awake()) return false;
        say.accept("the program is in the chip, the service is " + name);
        stand(name);
        return true;
    }

    /** Goes on with a chip that has our program or may get it. */
    private static void programOr(Chip.Program p) throws Stop {
        switch (p) {
            case STOCK, THERE -> {}
            case OLDER -> throw new Stop(Fault.RESTART, "an earlier program is in the chip");
            case OTHER_FIRMWARE -> throw new Stop(new Look(State.OTHER_FIRMWARE, null), 0, "the chip has another firmware");
            case NO_CHIP -> throw new Stop(NO_CHIP, WATCH_MS, "the chip does not answer");
            case NOT_TAKEN -> throw new Stop(Fault.CHIP, "the chip did not keep the program");
        }
    }

    /** The place, from the mark to the moment at which Android's Bluetooth has come to us. {@link #care} goes on from there. */
    private void stand(String name) throws Exception {
        marked = true;                                           // also if it is only half there
        if (!host.mark(name)) throw new Stop(Fault.SERVICE, "the mark was not kept");
        Link l = host.link();
        if (l == null) throw new Stop(Fault.SERVICE, "no Bluetooth service of the frozen interface");
        if (link != null) link.end();
        link = l;
        service = name;
        sure = refused = unheard = false;
        keptBy = settledAt = closedAt = goneAt = 0;
        untaken = 0;
        opened = false;
        display = new Display(l.pipe, ear(l), say);
        l.hears(this::wake);
        try {
            l.stand();
        } finally {
            ours |= l.holds();
        }
        if (!l.holds()) throw new Stop(Fault.SERVICE, "the place was not given");
        say.accept("in the place of the vendor's service");
        if (host.bluetoothWanted()) {                            // one that the user has switched off stays off, and finds us when it comes
            host.restartBluetooth();
            if (!comes(COMES_MS, l::open)) throw away("Android's Bluetooth does not come to us");
        }
        opened = l.open();
        synchronized (lock) { mending = false; }
        watchAt = host.now() + WATCH_MS * MS;
    }

    /** With the place given back it may work again, and each new try costs the remote once more. */
    private Stop away(String why) { return tooOften(strays) ? new Stop(Fault.SERVICE, why) : new Stop(NO_BLUETOOTH, BLUETOOTH_AGAIN_MS, why); }

    /** What the chip says through {@code l}. A link that has been left says nothing. */
    private Display.Ear ear(Link l) {
        return new Display.Ear() {
            @Override public void reset() {
                Broadcast b = broadcast;
                if (b != null && link == l) b.clock.clear();
                wake();
            }

            @Override public void address(int status) {
                if (status == Display.SILENT && link == l) unheard = true;
                else broadcast(status);
            }

            @Override public void broadcast(int status) {
                if (link != l) return;
                if (status > 0) refused = true;
                wake();
            }
        };
    }

    // ------------------------------------------------------------------ having

    private long care() throws Exception {
        if (!link.alive()) {
            vendorAgain("the vendor's service has died");
            return SOON_MS;
        }
        if (refused) {
            refused = false;
            // a chip that has started anew has no program, so it refuses too, and that is no answer
            if (chip.look() == Chip.Program.THERE) throw new Stop(Fault.CHIP, "the chip refuses the glasses");
            watchAt = 0;
        }
        if (host.now() >= watchAt) {
            watchAt = host.now() + WATCH_MS * MS;
            if (!link.holds()) {
                vendorAgain("somebody else has the place");
                return SOON_MS;
            }
            watch();
        }
        Look is = state();
        show(is);
        if (is.equals(ON) && host.now() >= wordsAt) {
            wordsAt = host.now() + WORDS_MS * MS;
            say.accept("screen " + broadcast.words() + " | " + chip.words());
        }
        return is.equals(STARTING) ? SOON_MS : Math.max(1, (watchAt - host.now()) / MS);
    }

    /** What we have at this moment, and the broadcast as it is wanted. */
    private Look state() throws Stop {
        long now = host.now();
        if (!link.open()) {
            boolean fell = opened;
            opened = false;
            keptBy = settledAt = 0;
            if (!host.bluetoothWanted()) {
                closedAt = 0;
                silence();
                return NO_BLUETOOTH;
            }
            if (fell && tooOften(falls)) throw new Stop(Fault.SERVICE, "Android's Bluetooth falls again and again");
            if (closedAt == 0) closedAt = now;
            if (now - closedAt < AWAY_MS * MS) return STARTING;
            // Android gives up after some tries of its own, and nobody else would switch it on
            throw away("Android's Bluetooth does not come back to us");
        }
        opened = true;
        closedAt = 0;
        if (goneAt != 0) return now - goneAt > AWAY_MS * MS ? NO_CHIP : STARTING;
        if (!display.kept()) {
            settledAt = 0;
            if (keptBy == 0) keptBy = now + COMES_MS * MS;
            if (now > keptBy) throw new Stop(Fault.CHIP, "the chip did not say that it keeps the address");
            if (unheard) {
                unheard = false;
                display.keep();
            }
            return STARTING;
        }
        keptBy = 0;
        if (!sure) {
            int init = host.process(service), caller = link.caller();
            if (init != 0 && caller != 0 && init != caller) throw new Stop(Fault.SERVICE, service + " is not the service that answers");
            sure = true;
        }
        if (settledAt == 0) settledAt = now + SETTLE_MS * MS;
        if (now < settledAt) return STARTING;
        if (!wish().broadcast()) {
            silence();
            return READY;
        }
        if (broadcast == null) tell();
        return display.sending() ? ON : STARTING;
    }

    /** The glasses are told the beat. */
    private void tell() {
        if (beat == null) {
            frames = new Frames(say);
            beat = host.beat(frames::seen);
        }
        Broadcast b = new Broadcast(host, display, frames, this::wish);
        broadcast = b;
        wordsAt = 0;
        if (quiet) b.close();                                    // it came in between, and has not seen this one
    }

    /** The broadcast ends, and with it the beat. */
    private void silence() {
        hush();
        if (beat != null) beat.close();
        beat = null;
        frames = null;
    }

    /** Only the broadcast: the beat goes on counting, for the eyes stay the same when it starts over another link. */
    private void hush() {
        Broadcast b = broadcast;
        broadcast = null;
        if (b != null) b.close();
    }

    /** Whether the chip still has the program, and does what it was told. */
    private void watch() throws Exception {
        Chip.Program p = chip.look();
        if (p == Chip.Program.STOCK) {
            say.accept("the chip has started anew");
            // it may be our program that makes it fall, so the last time the chip stays as it is
            if (untaken == 0 && tooOften(loads)) throw new Stop(Fault.CHIP, "the chip starts anew again and again");
            show(STARTING);
            stayUp();
            comes(SETTLE_MS, () -> false);
            p = chip.load();
            if (p == Chip.Program.THERE) {
                display.keep();
                if (broadcast != null) broadcast.again();
            }
        } else if (p == Chip.Program.THERE && link.open() && broadcast != null && broadcast.ageNs() > 2 * WATCH_MS * MS) {
            if (chip.sends()) display.sends();
            else {
                say.accept("the chip does not broadcast, it is told once more");
                broadcast.again();
            }
        }
        if (p == Chip.Program.NO_CHIP || p == Chip.Program.NOT_TAKEN && ++untaken < 2) {
            if (goneAt == 0) goneAt = host.now();
            return;
        }
        programOr(p);
        goneAt = 0;
        untaken = 0;
    }

    /** The vendor's service is another one now. It has registered itself, and so it has its place back, but Android's Bluetooth is still with us. */
    private void vendorAgain(String why) throws Exception {
        say.accept(why);
        stayUp();
        hush();
        show(STARTING);
        boolean often = tooOften(deaths);
        if (!comes(COMES_MS, this::vendorLives)) {
            host.restart(service);
            if (!comes(COMES_MS, this::vendorLives)) throw new Stop(Fault.SERVICE, "the vendor's service does not come back");
        }
        if (often) throw new Stop(Fault.SERVICE, "the vendor's service dies again and again");
        stand(service);
    }

    /** A service of the vendor is under the name, alive, and not ours. */
    private boolean vendorLives() {
        try {
            return host.link() != null;
        } catch (Exception e) {
            return false;
        }
    }

    // ------------------------------------------------------------------ giving back

    /** The one way out, whatever has happened. */
    private void back(Stop s) throws InterruptedException {
        if (quiet) return;                                       // the restart gives it back
        if (s.look != null && !s.look.equals(told)) say.accept(s.getMessage());
        giveBack();
        ended = s.look != null && s.againMs == 0;
        againAt = s.look == null || ended ? 0 : host.now() + s.againMs * MS;
        show(s.look == null ? Look.OFF : s.look);
    }

    /** Nothing in here may keep the rest from being done. */
    private void giveBack() throws InterruptedException {
        boolean back = true, on = true;
        Link l = link;
        if (l != null) stayUp();
        if (broadcast != null || beat != null) tried("the end of the broadcast", () -> {
            silence();
            return l == null || waitFor(1_000, l.pipe::idle);
        });
        if (ours) {
            back = tried("the vendor's place", () -> !l.holds() || l.give()) && vendorLives();
            if (!back) back = revived(service);
            on = !host.bluetoothWanted() || tried("Android's Bluetooth", host::restartBluetooth);
            stray = !back || !on;
        }
        if (l != null) l.end();
        link = null;
        display = null;
        ours = false;
        if (!marked) return;
        marked = false;
        if (stray) {
            say.accept(back ? "Android's Bluetooth is not on yet" : "the vendor's service is not there yet");
            synchronized (lock) { mending = true; }
            mendMs = MEND_MS;
            mendAt = host.now() + mendMs * MS;
        } else if (!mending()) host.mark("");
    }

    /** Android's Bluetooth is on, and not only still on ({@link #DIES_MS}): it went and came, or nothing has happened to it for so long. */
    private boolean staysOn(long ms) throws InterruptedException {
        long[] since = {0};
        boolean[] fell = {false};
        return waitFor(ms, () -> {
            if (!host.bluetoothOn()) {
                fell[0] = true;
                return false;
            }
            if (since[0] == 0) since[0] = host.now();
            return fell[0] || host.now() - since[0] >= DIES_MS * MS;
        });
    }

    private boolean revived(String name) throws InterruptedException {
        return tried("the vendor's service", () -> {
            host.restart(name);
            return waitFor(COMES_MS, this::vendorLives);
        });
    }

    private interface Try { boolean done() throws Exception; }

    private boolean tried(String what, Try t) throws InterruptedException {
        try {
            return t.done();
        } catch (InterruptedException e) {
            throw e;
        } catch (Exception e) {
            say.accept(what + ": " + e);
            return false;
        }
    }

    /**
     * Somebody has gone with the place: an earlier process of this app, or we could not bring everything back. Then nobody has the name, for the vendor's service registers only when it starts, and
     * Android's Bluetooth waits for it.
     */
    private void mend() throws Exception {
        stayUp();                                                // also at a dark screen: without this its remote is dead
        String name = host.mark().isEmpty() ? service : host.mark();
        boolean lives = vendorLives();
        for (int i = 0; i < OFTEN && !lives; i++) {
            say.accept("the vendor's service " + name + " has lost its place, it starts anew");
            lives = revived(name);
        }
        if (lives && wish().place() && !ended && host.awake() && host.now() >= againAt) {
            try {
                if (take()) return;
            } catch (Stop s) {
                back(s);
            }
            if (!mending() || mendAt > host.now()) return;
        }
        if (lives && (!host.bluetoothWanted() || !stray && staysOn(20_000) || tried("Android's Bluetooth", host::restartBluetooth))) {
            stray = false;
            host.mark("");
            synchronized (lock) { mending = false; }
            mendMs = MEND_MS;
            say.accept("the vendor's service has its place again");
            return;
        }
        if (wish().place() && !ended) {
            ended = !lives;                                      // a Bluetooth that is not on yet is tried until it is, and then the glasses go on by themselves
            show(lives ? NO_BLUETOOTH : new Look(State.FAILED, Fault.SERVICE));
        }
        mendAt = host.now() + mendMs * MS;
        mendMs = Math.min(MEND_LONGEST_MS, 2 * mendMs);
    }
}
