// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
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
 * it set or what it was told ({@link #changed}); (4) every change Core sees is the event {@link CoreProtocol#EV_STEREO}.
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

        /** Sends {@code mode} (a token or "off"): null when the unit took it, else why not (CoreProtocol.STEREO_*). */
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
     * The mode that a module holds, in memory that lasts until the next boot. When Core itself dies, its holder is forgotten and the 3D stays on the screen: the next Core finds
     * the mode here ({@link #left}).
     */
    public interface Mark {
        /** "" when no module holds one. */
        String get();

        void set(String mode);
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

    private final Unit unit;
    private final Receiver receiver;
    private final CoreEvents events;
    private final LongSupplier clock;
    /** Where a gone holder's mode goes off. */
    private final Executor worker;
    private final Mark mark;
    /** Held across the unit's reads and writes, one at a time; never together with a wait for this object's monitor. */
    private final Object io = new Object();
    /** Held across a receiver read (the receiver bridge); taken by module calls only. */
    private final Object rx = new Object();
    private Object holder;
    private String held;
    /** modules whose set runs now (their kill switch waits for it, then takes the mode back) */
    private final List<Object> writers = new ArrayList<>();
    private String mode;
    private long readAt;
    private Map<String, Object> lastReading;
    private long readingAt;

    /** {@code receiver}: null where the image has no receiver bridge. A gone holder's mode goes off on the reporting thread. */
    public StereoCap(Unit unit, Receiver receiver, CoreEvents events, LongSupplier clock) {
        this(unit, receiver, events, clock, Runnable::run);
    }

    /** {@code worker}: the thread a gone holder's mode goes off on, never the main or a HAL thread. */
    public StereoCap(Unit unit, Receiver receiver, CoreEvents events, LongSupplier clock, Executor worker) {
        this(unit, receiver, events, clock, worker, new Mark() {
            @Override public String get() { return ""; }

            @Override public void set(String mode) { }
        });
    }

    public StereoCap(Unit unit, Receiver receiver, CoreEvents events, LongSupplier clock, Executor worker, Mark mark) {
        this.unit = unit;
        this.receiver = receiver;
        this.events = events;
        this.clock = clock;
        this.worker = worker;
        this.mark = mark;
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
        worker.execute(() -> release(client));
    }

    /**
     * The mode changed outside Core's own writes (the user's menu row, the vendor, the end of a video): the event goes
     * out, and a holder whose mode no longer shows lets go (its mode is not on screen to give back).
     */
    public void changed(String now) {
        synchronized (this) {
            if (now == null || now.equals(mode)) return;
            mode = now;
            readAt = clock.getAsLong();
            if (holder != null && !now.equals(held)) hold(null, null);
        }
        events.post(CoreProtocol.EV_STEREO, now);
    }

    /** Under the monitor: {@code client} holds {@code mode} from now on, or nobody holds one. */
    private void hold(Object client, String mode) {
        holder = client;
        held = mode;
        mark.set(mode == null ? "" : mode);
    }

    /**
     * Core has started: the 3D mode that a module held when the Core before this one died goes off, if it still shows and no module has taken one since. A module that
     * wants it sets it again, and Auto 3D would take it for the user's. False when the projector does not say yet what it shows.
     */
    public boolean left() {
        synchronized (io) {
            String was = mark.get();
            synchronized (this) {
                if (holder != null || was == null || was.isEmpty()) return true;
            }
            try {
                String now = unit.read();
                if (now == null || was.equals(now) && unit.write(OFF) != null) return false;
                told(was.equals(now) ? OFF : now);
            } catch (Exception e) {
                return false;
            }
            mark.set("");
            return true;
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
                String why;
                if (!OFF.equals(want)) mark.set(want);             // before it shows: Core may die in between
                try {
                    why = unit.write(want);
                } catch (Exception e) {
                    why = CoreProtocol.STEREO_VENDOR;
                }
                if (why != null) {
                    synchronized (this) {
                        mark.set(held == null ? "" : held);
                    }
                    return refused(why);
                }
                synchronized (this) {
                    if (OFF.equals(want)) hold(null, null);        // whoever sent it, the holder's mode is no longer on screen
                    else hold(client, want);
                }
                told(want);
            }
        } finally {
            synchronized (this) {
                writers.remove(client);
            }
        }
        return info(client);
    }

    /** The holder lets go: its mode goes off when it still shows (after a set of it that still runs). */
    private void release(Object client) {
        if (!mine(client)) return;
        synchronized (io) {
            String was;
            synchronized (this) {
                if (!client.equals(holder)) return;
                was = held;
                hold(null, null);
            }
            String now;
            try {
                now = unit.read();
            } catch (Exception e) {
                now = null;
            }
            if (now != null && !now.equals(was)) {            // the user or the vendor changed it since: never touched
                told(now);
                return;
            }
            try {
                if (unit.write(OFF) == null) told(OFF);
            } catch (Exception e) {
                // the vendor did not answer: the next read shows what is on screen
            }
        }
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
                    String m;
                    try {
                        m = unit.read();
                    } catch (Exception e) {
                        m = null;
                    }
                    synchronized (this) {
                        readAt = now;
                    }
                    if (m != null) changed(m);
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
