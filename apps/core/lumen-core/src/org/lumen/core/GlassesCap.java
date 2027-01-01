// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;

import org.lumen.moduleapi.CorePort;
import org.lumen.moduleapi.CoreProtocol;

/**
 * Capability "glasses" (Core API level 20) for the module Bluetooth 3D glasses: the projector's own Bluetooth chip tells the glasses when each eye is to open. The family has the chip, the place
 * before the vendor's Bluetooth service and the way back ({@link Unit}); Core says who may have them, and when they go back.
 *
 * <p>Rules: (1) one module has the glasses, another one hears busy; (2) a broadcast ends at once when its module lets go, dies, is switched off or removed, and when Android goes to sleep;
 * (3) the place goes back with {@code back} at once, and else {@link #GRACE_MS} after the end of the module, for both ways start Android's Bluetooth anew and the remote is gone
 * meanwhile: a module that is back by then finds it as it was; (4) a sleep ends the run of the module, but not its place. Whoever has not come back for it {@link #CLAIM_MS} after the wake has
 * lost it; (5) a failure is forgotten when the user switches the module off and on, and not at a wake: a new try may take the remote away twice, just when the user has it in his hand; (6) nothing
 * waits here: a call says what is wanted and what there is, and each new state is the event {@link CoreProtocol#EV_GLASSES}.
 *
 * <p>Threads: any. The monitor guards the state and is held across no call of the unit that waits, for there is none.
 */
public final class GlassesCap implements CoreCalls.Capability {
    /** The family's side. Nothing in it waits for the chip, the vendor or Bluetooth. */
    public interface Unit {
        /** From now on this is wanted. The same once more changes nothing. {@link Wish#NOTHING} forgets a failure, also when another wish follows at once. */
        void want(Wish wish);

        Look look();

        /** Android is awake. */
        boolean awake();

        /** Android goes down: nothing starts any more. */
        boolean leaves();
    }

    /**
     * What is wanted of the glasses.
     *
     * @param place     they are taken. Without it nothing else counts
     * @param broadcast they hear the beat of the screen
     * @param swap      the other eye comes first
     * @param guardUs   so long both eyes stay shut at each edge of a picture
     * @param trimUs    so much later than the calibration of the model
     */
    public record Wish(boolean place, boolean broadcast, boolean swap, int guardUs, int trimUs) {
        public static final Wish NOTHING = new Wish(false, false, false, GUARD_US, 0);
    }

    /**
     * What they have now.
     *
     * @param state  one of the GLASSES_ states of the protocol
     * @param reason why, only with {@link CoreProtocol#GLASSES_FAILED}, else null
     */
    public record Look(String state, String reason) {
        public static final Look OFF = new Look(CoreProtocol.GLASSES_OFF, null);

        public Look { Objects.requireNonNull(state); }
    }

    /** The shut time at each edge: what a module may ask, and what it has without a word. */
    static final int GUARD_MIN_US = 500, GUARD_MAX_US = 3_000, GUARD_US = 1_200;
    /** So far to both sides a module may move the calibration. */
    static final int TRIM_MAX_US = 2_000;
    /** So long the place waits for a module that has ended while Android is awake, and after a wake for the one that had it before. */
    static final long GRACE_MS = 5_000L, CLAIM_MS = 60_000L;

    private final Unit unit;
    private final BiConsumer<String, String> events;
    /** The way back of a place that waits for its module. Whoever takes it or lets it go meanwhile calls nothing off: {@link #due} looks at what there is. */
    private final Debt debt;
    /** The module that has the glasses, in its life of now; null for none. */
    private Object holder;
    /** The package that the place and the numbers of {@link #wish} belong to, null for none. Without a {@link #holder} it waits for its module. */
    private String pkg;
    private Wish wish = Wish.NOTHING;
    /** The place was left at a sleep, and nobody has seen the projector awake since. */
    private boolean left;
    /** The run of the module that had it ended with a sleep, so the next one is no new wish of the user. */
    private boolean slept;
    /** The last state that an event has told. */
    private Look told = Look.OFF;

    /**
     * @param events hears the name and the value of each event (LumenCore.event)
     * @param worker where the place goes back later, never the main thread
     */
    public GlassesCap(Unit unit, BiConsumer<String, String> events, Debt.Worker worker) {
        this.unit = unit;
        this.events = events;
        debt = new Debt(worker, next -> due());
    }

    @Override public String[] verbs() { return new String[] {CoreProtocol.GLASSES_INFO, CoreProtocol.GLASSES_SET, CoreProtocol.GLASSES_BACK}; }

    @Override public Map<String, String> limits() {
        return Map.of("guard_min_us", String.valueOf(GUARD_MIN_US), "guard_max_us", String.valueOf(GUARD_MAX_US), "trim_max_us", String.valueOf(TRIM_MAX_US));
    }

    @Override public Map<String, Object> call(String verb, Map<String, Object> args, Object client) {
        return switch (verb) {
            case CoreProtocol.GLASSES_INFO -> info(client);
            case CoreProtocol.GLASSES_SET -> set(args, client);
            case CoreProtocol.GLASSES_BACK -> back(client);
            default -> null;
        };
    }

    private synchronized Map<String, Object> info(Object client) {
        Look now = unit.look();
        Map<String, Object> r = CorePort.args(CoreProtocol.KEY_STATE, now.state(), CoreProtocol.KEY_HELD, client.equals(holder), CoreProtocol.KEY_BUSY, busy(client));
        if (now.reason() != null) r.put(CoreProtocol.KEY_REASON, now.reason());
        if (holder == null) return r;
        r.put(CoreProtocol.KEY_VALUE, wish.broadcast() ? CoreProtocol.GLASSES_ON : CoreProtocol.GLASSES_READY);
        r.put(CoreProtocol.KEY_SWAP_EYES, wish.swap());
        r.put(CoreProtocol.KEY_GUARD_US, wish.guardUs());
        r.put(CoreProtocol.KEY_TRIM_US, wish.trimUs());
        return r;
    }

    private Map<String, Object> set(Map<String, Object> args, Object client) {
        String value = CorePort.s(args, CoreProtocol.KEY_VALUE);
        boolean on = CoreProtocol.GLASSES_ON.equals(value);
        if (!on && !CoreProtocol.GLASSES_READY.equals(value)) return CoreCalls.refused(CoreProtocol.GLASSES_NOT_A_VALUE);
        synchronized (this) {
            // what this module does not name stays as it was for it, and the numbers of another module are not its own
            Wish before = of(client).equals(pkg) ? wish : Wish.NOTHING;
            int guard = CorePort.i(args, CoreProtocol.KEY_GUARD_US, before.guardUs()), trim = CorePort.i(args, CoreProtocol.KEY_TRIM_US, before.trimUs());
            boolean swap = args.get(CoreProtocol.KEY_SWAP_EYES) instanceof Boolean other ? other : before.swap();
            if (guard < GUARD_MIN_US || guard > GUARD_MAX_US || trim < -TRIM_MAX_US || trim > TRIM_MAX_US) return CoreCalls.refused(CoreProtocol.GLASSES_NOT_A_VALUE);
            if (!unit.awake() || unit.leaves()) return CoreCalls.refused(CoreProtocol.GLASSES_NOT_NOW);
            if (busy(client)) return CoreCalls.refused(CoreProtocol.KEY_BUSY);
            boolean wakes = slept && of(client).equals(pkg);
            if (!client.equals(holder) && !wakes && ended()) unit.want(Wish.NOTHING); // the user has switched the module on anew, so the glasses are tried anew
            slept = false;
            holder = client;
            pkg = of(client);
            want(new Wish(true, on, swap, guard, trim));
            return info(client);
        }
    }

    /** At once, for somebody waits for it: the user, or a module that is about to end. */
    private synchronized Map<String, Object> back(Object client) {
        if (holder == null ? of(client).equals(pkg) : CoreCalls.sameApp(holder, client)) letGo();
        return info(client);
    }

    /**
     * The kill switch. The broadcast ends now, and the place waits a moment: a module that was updated or has crashed is back soon, and would take the remote away for some seconds twice.
     */
    @Override public synchronized void clientGone(Object client) {
        if (!client.equals(holder)) return;
        holder = null;
        silent();
        left = slept = !unit.awake();
        debt.owe(left ? CLAIM_MS : GRACE_MS);
    }

    /**
     * The time of the place has come. While Android sleeps nothing goes back: Bluetooth would start anew just when the remote has to wake the projector. From the first look at a projector that is
     * awake the module has another {@link #CLAIM_MS}.
     */
    private synchronized void due() {
        if (holder != null || pkg == null || unit.leaves()) return;
        boolean awake = unit.awake();
        if (awake && !left) {
            letGo();
            return;
        }
        left = !awake;
        debt.owe(CLAIM_MS);
    }

    /** The unit has another state. Any thread. */
    public void changed(Look now) {
        synchronized (this) {
            if (now.equals(told)) return;
            told = now;
        }
        events.accept(CoreProtocol.EV_GLASSES, now.state());
    }

    /** Android goes to sleep or down: the broadcast ends before the module hears of it. Returns at once. */
    public synchronized void asleep() { silent(); }

    /** All is as before, but nothing is sent. */
    private void silent() {
        if (wish.broadcast()) want(new Wish(true, false, wish.swap(), wish.guardUs(), wish.trimUs()));
    }

    private void letGo() {
        holder = null;
        pkg = null;
        want(Wish.NOTHING);
    }

    private void want(Wish now) {
        wish = now;
        unit.want(now);
    }

    /** The unit tries no more by itself, or not soon enough for a user who has just switched the module on. */
    private boolean ended() {
        String state = unit.look().state();
        return CoreProtocol.GLASSES_FAILED.equals(state) || CoreProtocol.GLASSES_OTHER_FIRMWARE.equals(state);
    }

    private boolean busy(Object client) { return holder != null && !CoreCalls.sameApp(holder, client); }

    private static String of(Object client) { return String.valueOf(CoreCalls.pkg(client)); }
}
