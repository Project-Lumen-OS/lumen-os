// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.LongSupplier;

import org.lumen.moduleapi.CoreProtocol;

/**
 * Capability "stereo" (Core API level 6): the projector's 3D mode for the 3D Store modules, on every model whose
 * hardware shows 3D. Core owns the vendor path ({@link Unit}: the stock 3D row of the menu with its stock refusals and
 * read-back on the families whose stock has one, a family's own runtime path where the stock hides it), the HDMI
 * receiver's 3D facts ({@link Receiver}, at most one read per {@link Receiver#minMs}) and the kill switch; the
 * algorithm (when to switch) lives in the module.
 *
 * <p>Rules: (1) a module may set any mode of {@link Unit#modes} or off; the last module that set a mode holds it (the
 * user's 3D row of a module wins over an automatic one, which then sees another holder and lets go); (2) the holder's
 * mode goes off when it lets go ({@code back}), stops, dies or is removed ({@link #clientGone}), but only while the mode
 * on screen is still the one it set: a mode the user or the vendor changed since is never touched; (3) the mode is read
 * from the unit at most once per {@link Unit#readMs} (a menu read costs vendor time), between reads Core answers what
 * it set or what it was told ({@link #changed}); (4) every change Core sees is the event {@link CoreProtocol#EV_STEREO}; (5) a
 * mode that a module has sent is owed until the screen shows another one: an off that the unit refuses, or takes without effect, is sent
 * again ({@link Debt}) and by the next Core ({@link #left}), and only then its {@link Mark} goes. The user, the vendor or another module
 * that changes the mode meanwhile ends that.
 *
 * <p>Threads: any. The unit's reads and writes (the menu engine waits for its main thread) run one at a time under a
 * lock of their own, the receiver's reads (the image's receiver bridge: seconds) under another; this object's monitor
 * only guards the state for a moment, so {@link #changed}, {@link #clientGone} and a fresh info never wait for a vendor
 * or bridge call (the pattern of a user report's ANR in hdmi_audio). A gone holder's mode goes off on the worker given at
 * construction, never on the thread that reports it (Core's gone thread is the family's HAL thread).
 */
public final class StereoCap implements CoreCalls.Capability {
    /** The family's 3D path. */
    public interface Unit {
        /** The 3D modes this unit takes (menu tokens, stock order, no "off"); empty = no 3D on this unit now. */
        List<String> modes();

        /** The mode on screen: a token of {@link #modes}, "off", or null when it could not be read. */
        String read() throws Exception;

        /**
         * Sends {@code mode} (a token or "off"): null when the unit took it, else why not (CoreProtocol.STEREO_*). STEREO_VENDOR and an
         * exception mean that the call may have reached the vendor, every other reason that nothing was sent.
         */
        String write(String mode) throws Exception;

        /** The shortest time between two reads of the mode. */
        long readMs();

        /** Core's listener for the modes the unit changes by itself (the end of a video, the vendor's refusal). */
        default void listen(java.util.function.Consumer<String> changed) {}
    }

    /** The HDMI receiver's reading of the input on screen (lumen-signal HdmiRxInfo through the image's bridge). */
    public interface Receiver {
        /** The reading now, null when the receiver has no signal or did not answer. */
        Reading read() throws Exception;

        /** The shortest time between two readings (a read stalls the receiver for a moment on some chips). */
        long minMs();

        /** True when a module may read it on a timer; false: only after a signal change (a read is costly here). */
        boolean periodic();
    }

    /**
     * The modes that modules have sent and that may still be on the screen, in memory that lasts until the next boot. When Core itself dies, its holder is forgotten and the
     * 3D stays on the screen: the next Core finds the mode here ({@link #left}).
     */
    public interface Mark {
        /** "" when there is none. */
        String get();

        /** One mode, or several with a comma between them while the vendor changes from one to the other. Throws when it is not kept: then nothing is sent to the vendor. */
        void set(String modes);
    }

    /** One receiver reading. */
    public static final class Reading {
        public final int port, width, height, structure;
        public final boolean interlaced;

        /** {@code structure}: the HDMI 3D_Structure the source announces, -1 none. */
        public Reading(int port, int width, int height, boolean interlaced, int structure) {
            this.port = port;
            this.width = width;
            this.height = height;
            this.interlaced = interlaced;
            this.structure = structure;
        }
    }

    public static final String OFF = CoreProtocol.STEREO_OFF;
    /** The first pause of a Core that has just started: the vendor and the menu start as well. */
    static final long LEFT_MS = 2_000L;

    private final Unit unit;
    private final Receiver receiver;
    private final CoreEvents events;
    private final LongSupplier clock;
    /** Where a gone holder's mode goes off. */
    private final Debt.Worker worker;
    private final Mark mark;
    /** The next try to switch off what is {@link #owed}. */
    private final Debt debt;
    /** Held across the unit's reads and writes, one at a time; never together with a wait for this object's monitor. */
    private final Object io = new Object();
    /** Held across a receiver read (the receiver bridge); taken by module calls only. */
    private final Object rx = new Object();
    private Object holder;
    private String held;
    /** The modes that modules have sent and that nobody has seen go: that of the holder, or what is owed without one. */
    private final Set<String> ours = new LinkedHashSet<>();
    /** The mode on its way to the vendor, and one whose way ended without a word of what became of it. */
    private String writing, late;
    /** What the mark has: {@link #ours} and {@link #writing}. */
    private String kept;
    /** The holder has just let go, so its mode goes off also while the unit cannot say what it shows. Under {@link #io}. */
    private boolean blind;
    /** modules whose set runs now (their kill switch waits for it, then takes the mode back) */
    private final List<Object> writers = new ArrayList<>();
    private String mode;
    private long readAt;
    private Map<String, Object> lastReading;
    private long readingAt;

    /** {@code receiver}: null where the image has no receiver bridge. A gone holder's mode goes off on the reporting thread, tried once. */
    public StereoCap(Unit unit, Receiver receiver, CoreEvents events, LongSupplier clock) {
        this(unit, receiver, events, clock, Debt.ONCE);
    }

    /** {@code worker}: the thread a gone holder's mode goes off on, never the main or a HAL thread. */
    public StereoCap(Unit unit, Receiver receiver, CoreEvents events, LongSupplier clock, Debt.Worker worker) {
        this(unit, receiver, events, clock, worker, new Mark() {
            @Override public String get() { return ""; }

            @Override public void set(String modes) { }
        });
    }

    public StereoCap(Unit unit, Receiver receiver, CoreEvents events, LongSupplier clock, Debt.Worker worker, Mark mark) {
        this.unit = unit;
        this.receiver = receiver;
        this.events = events;
        this.clock = clock;
        this.worker = worker;
        this.mark = mark;
        debt = new Debt(worker, this::again);
        String before = mark.get();
        if (before != null) for (String m : before.split(",")) if (!m.isEmpty()) ours.add(m);
        kept = String.join(",", ours);
        unit.listen(this::changed);
    }

    @Override public String[] verbs() {
        if (unit.modes().isEmpty()) return new String[0];
        List<String> v = new ArrayList<>(List.of(CoreProtocol.STEREO_INFO, CoreProtocol.STEREO_SET, CoreProtocol.STEREO_BACK));
        if (receiver != null) v.add(CoreProtocol.STEREO_RECEIVER);
        return v.toArray(new String[0]);
    }

    @Override public Map<String, String> limits() {
        if (unit.modes().isEmpty()) return Collections.emptyMap();
        Map<String, String> m = new LinkedHashMap<>();
        m.put("modes", String.join(",", unit.modes()));
        m.put("mode_ms", String.valueOf(unit.readMs()));
        if (receiver != null) {
            m.put("receiver_ms", String.valueOf(receiver.minMs()));
            m.put("receiver_periodic", String.valueOf(receiver.periodic()));
        }
        return m;
    }

    @Override public Map<String, Object> call(String verb, Map<String, Object> args, Object client) throws Exception {
        if (unit.modes().isEmpty()) return null;
        switch (verb) {
            case CoreProtocol.STEREO_INFO: return info(client);
            case CoreProtocol.STEREO_SET: return set(args, client);
            case CoreProtocol.STEREO_BACK: {
                release(client);
                return info(client);
            }
            case CoreProtocol.STEREO_RECEIVER: return receiver == null ? null : reading();
            default: return null;
        }
    }

    /** The kill switch: returns at once; the holder's mode goes off on the worker (after a set of it that still runs). */
    @Override public void clientGone(Object client) {
        if (!mine(client)) return;
        worker.post(() -> release(client), 0);
    }

    /**
     * The mode changed outside Core's own writes (the user's menu row, the vendor, the end of a video): the event goes
     * out, and a holder whose mode no longer shows lets go (its mode is not on screen to give back). A mode that was still owed is
     * none any more: from now on the screen has what somebody else has chosen.
     */
    public void changed(String now) {
        synchronized (this) {
            if (now == null || now.equals(mode)) return;
            mode = now;
            readAt = clock.getAsLong();
            if (!now.equals(held)) {
                holder = null;
                held = null;
                ours.clear();
                keep();                                       // a mode on its way right now stays in it
            }
        }
        events.post(CoreProtocol.EV_STEREO, now);
    }

    /**
     * The menu tells that its row was set to {@code now}: true when that is the word of a write of Core's own, which is no choice of the
     * user. It may come late, after the menu gave up waiting for the vendor. Never waits.
     */
    public synchronized boolean own(String now) {
        if (now.equals(writing)) return true;
        if (!now.equals(late)) return false;
        late = null;
        return true;
    }

    /** Under the monitor: the mark has every mode that a module has or may have on the screen now. */
    private void keep() {
        Set<String> all = new LinkedHashSet<>(ours);
        if (writing != null && !OFF.equals(writing)) all.add(writing);
        String now = String.join(",", all);
        if (now.equals(kept)) return;
        mark.set(now);
        kept = now;
    }

    /** A mode of a module may be on the screen, and nobody holds it. */
    private synchronized boolean owed() { return holder == null && !ours.isEmpty(); }

    /**
     * Core has started: the 3D mode that a module held when the Core before this one died goes off, if it still shows and no module has taken one since. A module that
     * wants it sets it again, and Auto 3D would take it for the user's. False when the projector does not say yet what it shows, or does not switch: it is asked again.
     */
    public boolean left() {
        synchronized (io) {
            if (owed()) giveBack(LEFT_MS);
            return !owed();
        }
    }

    /** {@code client} holds the mode or is setting one now. */
    private synchronized boolean mine(Object client) {
        return client.equals(holder) || writers.contains(client);
    }

    private Map<String, Object> set(Map<String, Object> args, Object client) throws Exception {
        Object v = args == null ? null : args.get(CoreProtocol.KEY_VALUE);
        String want = v instanceof String ? (String) v : null;
        if (want == null || !(OFF.equals(want) || unit.modes().contains(want))) return refused(CoreProtocol.STEREO_NOT_A_MODE);
        synchronized (this) {
            writers.add(client);
        }
        try {
            synchronized (io) {
                String why = send(want);
                if (why != null) {
                    notTaken(want, why);
                    return refused(why);
                }
                taken(want, client);
            }
        } finally {
            synchronized (this) {
                writers.remove(client);
            }
        }
        return info(client);
    }

    /** Under {@link #io}: null when the unit took {@code mode}. The mark has it before the vendor does, for Core may die in between. */
    private String send(String mode) {
        synchronized (this) {
            writing = mode;
            late = null;
            try {
                keep();
            } catch (RuntimeException e) {
                writing = null;
                throw e;
            }
        }
        try {
            return unit.write(mode);
        } catch (Exception e) {
            return CoreProtocol.STEREO_VENDOR;
        }
    }

    /** Under {@link #io}: {@code client} holds {@code want} from now on, or with an off nobody holds a mode, whoever sent it. */
    private void taken(String want, Object client) {
        boolean on = !OFF.equals(want);
        synchronized (this) {
            writing = null;
            holder = on ? client : null;
            held = on ? want : null;
            if (on) {
                ours.clear();
                ours.add(want);
                keep();
            }
        }
        if (on) {
            told(want);
            return;
        }
        blind = false;
        if (!confirmed()) debt.owe(Debt.FIRST_MS);
    }

    /** Under {@link #io}: the module hears a refusal. If the vendor shows the mode all the same, or does not say, it is owed. */
    private void notTaken(String want, String why) {
        boolean sent = !OFF.equals(want) && CoreProtocol.STEREO_VENDOR.equals(why);
        synchronized (this) {
            writing = null;
            if (sent) ours.add(want);
            keep();
        }
        if (!sent) return;
        blind = false;
        String now = look();
        if (now != null) {
            seen(now);
            if (owed()) giveBack(Debt.FIRST_MS);
            return;
        }
        synchronized (this) {
            late = want;
        }
        if (owed()) debt.owe(Debt.FIRST_MS);
    }

    /** The holder lets go: its mode goes off when it still shows (after a set of it that still runs). */
    private void release(Object client) {
        if (!mine(client)) return;
        synchronized (io) {
            synchronized (this) {
                if (!client.equals(holder)) return;
                holder = null;                                // out at once; the mode is owed until it is off
                held = null;
            }
            blind = true;
            giveBack(Debt.FIRST_MS);
        }
    }

    /** The time of the next try has come. When the mode is off, somebody else's or a new holder's by now, there is nothing to do. */
    private void again(long next) {
        synchronized (io) {
            debt.paid();                                      // no other try is on its way
            if (owed()) giveBack(next);
        }
    }

    /** Under {@link #io}: what is owed goes off, or is tried again in {@code next} ms. */
    private void giveBack(long next) {
        if (!goesOff()) debt.owe(next);
    }

    /** Under {@link #io}: true when no mode of a module is on the screen any more. */
    private boolean goesOff() {
        String now = look();
        if (now != null) {
            seen(now);
            if (!owed()) return true;                         // the user or the vendor changed it since: never touched
        } else if (!blind) {
            return false;
        }
        String why = send(OFF);
        synchronized (this) {
            writing = null;
        }
        if (why != null) return false;
        blind = false;                                        // from now on only a look tells whether one more is needed
        return confirmed();
    }

    /** Under {@link #io}, after an off that the unit took: whether the screen says so too. */
    private boolean confirmed() {
        String now = owed() ? look() : OFF;
        if (now == null) told(OFF);
        else seen(now);
        return !owed();
    }

    /** Under {@link #io}: the mode on screen now, null when the unit does not say. */
    private String look() {
        try {
            return unit.read();
        } catch (Exception e) {
            return null;
        }
    }

    /** Under {@link #io}: the screen shows {@code now}. What a module sent and is not there is not owed any more. */
    private void seen(String now) {
        synchronized (this) {
            late = null;
            if (!now.equals(held)) {
                holder = null;
                held = null;
            }
            ours.retainAll(Collections.singleton(now));
            keep();
        }
        told(now);
    }

    private void told(String now) {
        synchronized (this) {
            readAt = clock.getAsLong();
            if (now.equals(mode)) return;
            mode = now;
        }
        events.post(CoreProtocol.EV_STEREO, now);
    }

    private synchronized boolean stale(long now) {
        return mode == null || now - readAt >= unit.readMs();
    }

    private Map<String, Object> info(Object client) {
        if (stale(clock.getAsLong())) {
            synchronized (io) {
                long now = clock.getAsLong();
                if (stale(now)) {                                 // nobody read it while this waited
                    String m = look();
                    synchronized (this) {
                        readAt = now;
                    }
                    if (m != null) seen(m);
                    if (owed() && !debt.open()) debt.owe(Debt.FIRST_MS);
                }
            }
        }
        String[] options = unit.modes().toArray(new String[0]);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put(CoreProtocol.KEY_OPTIONS, options);
        synchronized (this) {
            if (mode != null) r.put(CoreProtocol.KEY_VALUE, mode);
            r.put(CoreProtocol.KEY_HELD, holder != null && holder.equals(client));
            r.put(CoreProtocol.KEY_BUSY, holder != null && !CoreCalls.sameApp(holder, client));
        }
        return r;
    }

    private Map<String, Object> reading() throws Exception {
        synchronized (rx) {
            long now = clock.getAsLong();
            synchronized (this) {
                if (lastReading != null && now - readingAt < receiver.minMs()) return lastReading;
            }
            Reading x;
            try {
                x = receiver.read();
            } catch (Exception e) {
                x = null;
            }
            Map<String, Object> r;
            if (x == null) {
                r = refused(CoreProtocol.STEREO_NO_SIGNAL);
            } else {
                r = new LinkedHashMap<>();
                r.put(CoreProtocol.KEY_PORT, x.port);
                r.put(CoreProtocol.KEY_WIDTH, x.width);
                r.put(CoreProtocol.KEY_HEIGHT, x.height);
                r.put(CoreProtocol.KEY_INTERLACED, x.interlaced);
                r.put(CoreProtocol.KEY_STRUCTURE, x.structure);
            }
            synchronized (this) {
                readingAt = now;
                lastReading = r;
            }
            return r;
        }
    }

    private static Map<String, Object> refused(String why) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put(CoreProtocol.KEY_REFUSED, true);
        r.put(CoreProtocol.KEY_REASON, why);
        return r;
    }

    /** For the tests and the log: the mode the holder set, null when nobody holds one. */
    synchronized String held() {
        return held;
    }
}
