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
 * lost it; (5) nothing waits here: a call says what is wanted and what there is, and each new state is the event {@link CoreProtocol#EV_GLASSES}.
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

    /**
     * @param events hears the name and the value of each event (LumenCore.event)
     * @param worker where the place goes back later, never the main thread
     */
    public GlassesCap(Unit unit, BiConsumer<String, String> events, Debt.Worker worker) {
        this.unit = unit;
    }

    @Override public String[] verbs() { return new String[] {CoreProtocol.GLASSES_INFO, CoreProtocol.GLASSES_SET, CoreProtocol.GLASSES_BACK}; }

    @Override public Map<String, String> limits() {
        return Map.of("guard_min_us", String.valueOf(GUARD_MIN_US), "guard_max_us", String.valueOf(GUARD_MAX_US), "trim_max_us", String.valueOf(TRIM_MAX_US));
    }

    @Override public Map<String, Object> call(String verb, Map<String, Object> args, Object client) {
        return switch (verb) {
            case CoreProtocol.GLASSES_INFO, CoreProtocol.GLASSES_BACK -> CorePort.args(CoreProtocol.KEY_STATE, unit.look().state());
            case CoreProtocol.GLASSES_SET -> CoreCalls.refused(CoreProtocol.GLASSES_NOT_NOW);
            default -> null;
        };
    }

    /** The unit has another state. Any thread. */
    public void changed(Look now) {}

    /** Android goes to sleep or down: the broadcast ends before the module hears of it. Returns at once. */
    public void asleep() {}
}
