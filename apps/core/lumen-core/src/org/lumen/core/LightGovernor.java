// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.lumen.moduleapi.CoreProtocol;

/**
 * Lumen Core's capability "light": the one way a Store module changes the light,
 * with the safety in Core, not in the module. A family hands over its light ({@link Hal}: the stock calls it already
 * makes) and its limits ({@link Limits}: per model data); Core then enforces for every module:
 *
 * <ul>
 *   <li>range: a dim is clamped to the family's floor and to the user's own light (never brighter than he set it);
 *   <li>rate: at most one dim per {@link Limits#writeMs}, an off at least {@link Limits#offMs} after the last on;
 *   <li>one holder per kind (off has priority over dim); another module gets "busy";
 *   <li>lease: a holder that has not called for {@link Limits#leaseMs} gets its light back (a hung module);
 *   <li>kill switch: a holder that dies, is stopped or removed ({@link #clientGone}) gets its light back at once;
 *   <li>journal: before the light goes off or dimmed a RAM mark is written ({@link Journal}), so a restart of Core
 *       gives it back ({@link #restore}); a sleep parks the holders and the wake gives the light back ({@link #waking}).
 * </ul>
 *
 * Nothing is written while the light is the user's own: an "on" or "back" of a module that holds nothing makes no HAL
 * call. Plain Java; the family's HAL thread is the caller's. The lock of this object keeps the calls to the vendor in their order, so it is
 * held for as long as the vendor takes. The main thread never takes it: {@link #sleep}, {@link #waking}, {@link #userChanged},
 * {@link #heldOff} and {@link #heldDim} are without it.
 */
public final class LightGovernor implements CoreCalls.Capability {
    /** The family's light, the calls it already makes (runtime only, nothing stored). */
    public interface Hal {
        /** The user's own light on the full scale (per mille), negative when it cannot be read. */
        int user() throws Exception;

        /** The light at {@code permille} of the full scale, runtime only. */
        void dim(int permille) throws Exception;

        /** The user's own light back after a dim, runtime only. */
        void back() throws Exception;

        /** The light off (picture mute), runtime only. */
        void off() throws Exception;

        /** The light on again after {@link #off}. */
        void on() throws Exception;

        /** The user's own Turn off screen holds the light off: Core switches nothing on or off then. */
        boolean userOff();

        /** The family says the light must stay the user's now (HDR, 3D, game, light off, the vendor's dynamic black). */
        boolean paused();
    }

    /** The RAM marks of what a module holds (kind {@link #DIM} or {@link #OFF}), kept over a restart of Core in one boot. */
    public interface Journal {
        boolean owed(String kind);

        void owe(String kind, boolean held);
    }

    public interface Clock { long now(); }

    public static final String DIM = "dim", OFF = "off";

    /** Per model: the light's scale and what Core lets a module do with it (the family's data). */
    public static final class Limits {
        /** The lowest dim (per mille of the full scale); MT9681: 0, the unit's calibrated lowest step. */
        public final int floor;
        /** The full scale. */
        public final int full;
        /** Shortest time between two dims, ms (each is a laser current write over I2C). */
        public final long writeMs;
        /** Shortest time between an on and the next off, ms (no flicker faster than this). */
        public final long offMs;
        /** A holder that makes no call for this long gets its light back, ms. */
        public final long leaseMs;
        /** The user's light is read again after this long, ms (a change the family did not make itself). */
        public final long userMs;

        public Limits(int floor, int full, long writeMs, long offMs, long leaseMs, long userMs) {
            this.floor = Math.max(0, Math.min(full, floor));
            this.full = full;
            this.writeMs = writeMs;
            this.offMs = offMs;
            this.leaseMs = leaseMs;
            this.userMs = userMs;
        }
    }

    private final Hal hal;
    private final Limits lim;
    private final Journal journal;
    private final Clock clock;
    private final CoreEvents events;
    private volatile Object dimHolder, offHolder;
    private long dimAt = -1, onAt = -1, userAt;
    /** The last call of the module that holds the dim, the light off. */
    private long dimCall, offCall;
    private int user = -1;
    /** The user's level was written since the last read of it ({@link #userChanged}). */
    private volatile boolean userStale;
    /**
     * The vendor did not take a light back when somebody let go of it, so it is still off or low and nobody holds it. {@link #tick} asks
     * again until the vendor takes it.
     */
    private boolean owing;
    /** The level a module's dim holds now (per mille), valid while {@link #dimHolder} holds it. */
    private int dimLevel = -1;
    /**
     * Odd while Android sleeps, and another number with every sleep and every wake. A wake that waits for the thread of the vendor knows by
     * it whether the projector has gone to sleep again meanwhile.
     */
    private final AtomicInteger nights = new AtomicInteger();

    public LightGovernor(Hal hal, Limits lim, Journal journal, Clock clock, CoreEvents events) {
        this.hal = hal;
        this.lim = lim;
        this.journal = journal;
        this.clock = clock;
        this.events = events;
    }

    @Override public String[] verbs() { return new String[] {"info", "user", "dim", "back", "off", "on", "state"}; }

    @Override public Map<String, String> limits() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("floor", String.valueOf(lim.floor));
        m.put("full", String.valueOf(lim.full));
        m.put("write_ms", String.valueOf(lim.writeMs));
        m.put("off_ms", String.valueOf(lim.offMs));
        m.put("lease_ms", String.valueOf(lim.leaseMs));
        m.put("ceiling", "user");
        return m;
    }

    @Override public Map<String, Object> call(String verb, Map<String, Object> args, Object client) throws Exception {
        Map<String, Object> r = new LinkedHashMap<>();
        switch (verb) {
            case "info":
                for (Map.Entry<String, String> e : limits().entrySet()) r.put(e.getKey(), e.getValue());
                return r;
            case "user":
                r.put(CoreProtocol.KEY_USER, user(true));
                return r;
            case "dim":
                return dim(client, intArg(args, CoreProtocol.KEY_PERMILLE));
            case "back":
                back(client);
                return Collections.emptyMap();
            case "off":
                return off(client);
            case "on":
                on(client);
                return Collections.emptyMap();
            case "state":
                synchronized (this) {
                    r.put(CoreProtocol.KEY_HELD, client.equals(dimHolder) || client.equals(offHolder));
                    r.put(CoreProtocol.KEY_USER_OFF, hal.userOff());
                }
                r.put(CoreProtocol.KEY_PAUSED, hal.paused());
                return r;
            default:
                return null;
        }
    }

    /**
     * The light on screen now for the line of the HUD (per mille of {@link #full}): 0 while a module holds it off, the level
     * a module's dim holds, else the user's own light (read again when older than {@link Limits#userMs}); -1 when it
     * cannot be read. A read only: never a vendor write.
     */
    public synchronized int shown() {
        if (offHolder != null) return 0;
        if (dimHolder != null) return dimLevel;
        try {
            return user(false);
        } catch (Exception e) {
            return -1;
        }
    }

    /** The full scale of {@link #shown} (Limits.full). */
    public int full() { return lim.full; }

    /**
     * The family wrote the user's light level: the next dim reads it before it writes, so a module is never brighter than
     * the level he just chose. Without the lock, so the family's HAL thread never waits for a module's call.
     */
    public void userChanged() { userStale = true; }

    /**
     * The user's light, read again when he changed it or when older than {@link Limits#userMs} ({@code now}: a module
     * asked, read it now).
     */
    private synchronized int user(boolean now) throws Exception {
        long t = clock.now();
        if (now || userStale || user < 0 || t - userAt >= lim.userMs) {
            userStale = false;                              // before the read: a change during it is read again
            int u = hal.user();
            if (u >= 0) {
                user = Math.min(lim.full, u);
                userAt = t;
            }
        }
        return user;
    }

    private synchronized Map<String, Object> dim(Object client, int ask) throws Exception {
        Map<String, Object> r = new LinkedHashMap<>();
        if (ask == Integer.MIN_VALUE) throw new IllegalArgumentException("no permille");
        if ((offHolder != null && !CoreCalls.sameApp(client, offHolder)) || (dimHolder != null && !CoreCalls.sameApp(client, dimHolder))) {
            r.put(CoreProtocol.KEY_BUSY, true);
            return r;
        }
        long now = clock.now();
        dimCall = now;
        if (asleep()) {
            r.put(CoreProtocol.KEY_LIMITED, true);
            return r;
        }
        int u = user(false);
        int ceiling = u < 0 ? lim.full : u;
        int want = Math.max(lim.floor, Math.min(ceiling, ask));
        if (want != ask) r.put(CoreProtocol.KEY_CLAMPED, true);
        if (asleep() || dimAt >= 0 && now - dimAt < lim.writeMs) {              // asleep since the read of the user's light
            r.put(CoreProtocol.KEY_LIMITED, true);
            return r;
        }
        boolean below = want < ceiling;
        if (below) {
            journal.owe(DIM, true);
            dimHolder = client;
        }
        try {
            hal.dim(want);
        } catch (Exception e) {
            giveBack();                                     // unknown state: the user's light, then the module learns
            throw e;
        }
        dimAt = now;
        dimLevel = want;
        if (!below) {
            journal.owe(DIM, false);
            dimHolder = null;
        }
        r.put(CoreProtocol.KEY_PERMILLE, want);
        return r;
    }

    /**
     * The app itself lowers the light for a while, its screensaver: down to {@code permille} and never up, without a lease, until
     * {@link #handBack}. A module that dims loses its hold and is told so, and hears "busy" as long as this lasts. False, and nothing
     * is written: the light is parked for a sleep, cannot be read, or is that low already.
     */
    public synchronized boolean lower(Object owner, int permille) throws Exception {
        if (asleep()) return false;
        int want = Math.max(lim.floor, permille);
        if (want >= user(true) || asleep()) return false;   // also a light that cannot be read, which is below any
        boolean taken = dimHolder != null && !dimHolder.equals(owner);
        journal.owe(DIM, true);
        dimHolder = owner;
        dimCall = Long.MAX_VALUE;                           // no lease: never silent for too long
        try {
            hal.dim(want);
        } catch (Exception e) {
            giveBack();
            throw e;
        }
        dimAt = clock.now();
        dimLevel = want;
        if (taken && events != null) events.post(CoreProtocol.EV_LIGHT_BACK, "screensaver");
        return true;
    }

    /** The end of {@link #lower}: the light of the user back, at the wake if the projector sleeps. Nothing when it is not held. */
    public synchronized void handBack(Object owner) throws Exception { back(owner); }

    private synchronized void back(Object client) throws Exception {
        if (!client.equals(dimHolder)) return;              // not held: the light is the user's, no call
        dimHolder = null;
        if (asleep()) return;                               // parked: the wake gives it back
        undim();
    }

    /** Under the lock: the user's light level back, the mark cleared. */
    private void undim() throws Exception {
        owing = true;                                       // until the vendor has taken it
        hal.back();
        journal.owe(DIM, false);
        dimAt = -1;
        owing = owed();
    }

    /** Under the lock: a light is off or low, and nobody holds it. */
    private boolean owed() { return offHolder == null && journal.owed(OFF) || dimHolder == null && journal.owed(DIM); }

    private synchronized Map<String, Object> off(Object client) throws Exception {
        Map<String, Object> r = new LinkedHashMap<>();
        if (offHolder != null && !CoreCalls.sameApp(client, offHolder)) {
            r.put(CoreProtocol.KEY_BUSY, true);
            return r;
        }
        long now = clock.now();
        offCall = now;
        if (hal.userOff()) {
            r.put(CoreProtocol.KEY_USER_OFF, true);
            return r;
        }
        if (asleep() || (onAt >= 0 && now - onAt < lim.offMs)) {
            r.put(CoreProtocol.KEY_LIMITED, true);
            return r;
        }
        journal.owe(OFF, true);
        offHolder = client;
        try {
            hal.off();
        } catch (Exception e) {
            relight();
            throw e;
        }
        return Collections.emptyMap();
    }

    private synchronized void on(Object client) throws Exception {
        if (!client.equals(offHolder)) return;              // not held: no call
        if (asleep()) {
            offHolder = null;                               // parked: the wake gives it back
            return;
        }
        relight();
    }

    /** Under the lock: the light on unless the user's own Turn off screen holds it, the mark cleared. */
    private void relight() throws Exception {
        offHolder = null;
        if (!hal.userOff()) {
            owing = true;                                   // until the vendor has taken it
            hal.on();
            onAt = clock.now();
        }
        journal.owe(OFF, false);
        owing = owed();
    }

    /** Under the lock: what is owed and nobody holds. */
    private void giveBackOwed() {
        try {
            if (offHolder == null && journal.owed(OFF)) relight();
            if (dimHolder == null && journal.owed(DIM)) undim();
            owing = owed();                                 // a module may have taken it over
        } catch (Exception ignored) {
            // the next tick asks again
        }
    }

    /** Under the lock: everything any module holds back now (no throw: the next path still runs). */
    private void giveBack() {
        try {
            if (offHolder != null || journal.owed(OFF)) relight();
        } catch (Exception ignored) {
            // the mark stays: the next restore tries again
        }
        try {
            if (dimHolder != null || journal.owed(DIM)) {
                dimHolder = null;
                undim();
            }
        } catch (Exception ignored) {
            // the mark stays, and tick asks again
        }
    }

    /**
     * The kill switch: a module died, stopped or was removed; what it held comes back at once (at the wake if asleep). What it took since
     * then, back with a new process, is a hold of its next life and stays.
     */
    @Override public synchronized void clientGone(Object client) {
        try {
            if (client.equals(offHolder)) on(client);
        } catch (Exception ignored) {
            // the mark stays: restore at the next start
        }
        try {
            if (client.equals(dimHolder)) back(client);
        } catch (Exception ignored) {
            // the mark stays
        }
    }

    /** The family takes the light back from every module now (a source change); modules learn it as an event. */
    public synchronized void release(String why) {
        boolean held = offHolder != null || dimHolder != null || journal.owed(OFF) || journal.owed(DIM);
        if (!asleep()) giveBack();
        if (held && events != null) events.post(CoreProtocol.EV_LIGHT_BACK, why);
    }

    /** Core started (the projector app): what a module left in this boot comes back ({@code boot}: the light on once). */
    public synchronized void restore(boolean boot) {
        try {
            if (journal.owed(OFF) || boot) relight();
        } catch (Exception ignored) {
            // the mark stays
        }
        try {
            if (journal.owed(DIM)) undim();
        } catch (Exception ignored) {
            // the mark stays
        }
        dimHolder = offHolder = null;
    }

    /** Android sleeps: the standby owns the light; holders are parked, nothing is written until the wake. At once, whatever the vendor does. */
    public void sleep() { nights.updateAndGet(n -> n + 1 + (n & 1)); }

    /**
     * Android woke. The answer, for the thread of the vendor, gives back the light that a module left off or dimmed, then modules may act
     * again. It does nothing when the projector has gone to sleep again before it runs.
     */
    public Runnable waking() {
        final int night = nights.get();
        return () -> wake(night);
    }

    private synchronized void wake(int night) {
        if (!nights.compareAndSet(night, night + (night & 1))) return;
        Object off = offHolder, dim = dimHolder;
        offHolder = dimHolder = null;
        try {
            if (off != null || journal.owed(OFF)) relight();
        } catch (Exception ignored) {
            // the mark stays
        }
        if (asleep()) return;                               // the marks stay for the next wake
        try {
            if (dim != null || journal.owed(DIM)) undim();
        } catch (Exception ignored) {
            // the mark stays
        }
    }

    private boolean asleep() { return (nights.get() & 1) != 0; }

    /** A module's frame came (frames.*): its lease runs on. */
    public synchronized void renew(Object client) {
        long now = clock.now();
        if (client.equals(dimHolder)) dimCall = now;
        if (client.equals(offHolder)) offCall = now;
    }

    /**
     * The lease watchdog (Core calls it about four times a lease): a holder silent past the lease gets its light back, and one that the vendor
     * did not take back is asked for again.
     */
    public synchronized void tick() {
        long now = clock.now();
        if (owing && !asleep()) giveBackOwed();
        try {
            if (offHolder != null && !asleep() && now - offCall > lim.leaseMs) relight();
        } catch (Exception ignored) {
            // the mark stays
        }
        try {
            if (dimHolder != null && !asleep() && now - dimCall > lim.leaseMs) back(dimHolder);
        } catch (Exception ignored) {
            // the mark stays
        }
    }

    /** The process crashes: everything back first (the crash handler), then the system's handler. */
    public Thread.UncaughtExceptionHandler onCrash(Thread.UncaughtExceptionHandler next) {
        return (th, e) -> {
            try {
                synchronized (this) {
                    giveBack();
                }
            } catch (Throwable ignored) {
                // the next start's restore tries again
            }
            if (next != null) next.uncaughtException(th, e);
        };
    }

    /** True while a module holds the light off (the family's pause of a dim: off has priority). */
    public boolean heldOff() { return offHolder != null; }

    /** True while a module holds the light dimmed. */
    public boolean heldDim() { return dimHolder != null; }

    private static int intArg(Map<String, Object> args, String key) {
        Object v = args == null ? null : args.get(key);
        if (v instanceof Integer) return (Integer) v;
        if (v instanceof Long) return (int) Math.max(Integer.MIN_VALUE + 1, Math.min(Integer.MAX_VALUE, (Long) v));
        return Integer.MIN_VALUE;
    }
}
