// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

import org.lumen.aipq.DynamicLight;
import org.lumen.aipq.ThreeDBlack;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.projector.game.GameState;
import org.lumen.projector.hal.StereoGmpf;

import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * The light that a module may dim, only at runtime, and when it has to leave it alone.
 * The light ({@link Light}) is DisplayManager 116 setUserLumensModeAndLevel with bSave 0, with the user's level (7) as the full light and the same call at that level as
 * the way back. The vendor's dynamic black, which a module may hold off beside it, is another matter: the vendor stores that off ({@link DbleSwitch}, {@link DbleLease}).
 *
 * <p>HDR, 3D, the game mode, the light off, a light of the vendor's own ({@link DimHal#ownLight}) and a dynamic black that the user turned on against the lease pause the
 * rule of the module. One that the vendor turned on by itself after a new signal or picture mode goes off again.
 */
final class RuntimeLight {
    private RuntimeLight() {}

    /** The family's DBLE switch under the lease. */
    private static final DbleSwitch DBLE = DbleSwitch.SHARED;
    /** The HAL thread: a DBLE the vendor re-applied under a hold goes off again there (DbleSwitch.retake). */
    private static volatile Executor hal = Runnable::run;

    /** App start: the dynamic black with its key; one that an earlier run left off comes back (the module takes it again). */
    static void install(Supplier<ThreeDBlack.Setting> dble, Executor halThread) {
        DBLE.install(dble);
        hal = halThread;
        halThread.execute(DBLE::back);
    }

    /**
     * The light of the family: DM 116 runtime only, the user's stored level as the full light. While the vendor has a light of its own that level says
     * nothing about the lasers, so nobody dims from it and nobody goes back to it.
     */
    static final class Light {
        private final DimHal h;
        private final BooleanSupplier blackFrameOff;
        private final LongSupplier clock;
        private final StateLog log;
        /** {@link DimHal#ownLight} as it was read last, and when. Under the lock of this object. */
        private String own;
        private long ownAt;
        /** {@link #own} has to be read again. */
        private volatile boolean stale = true;
        /** The lasers may still have a dim: the vendor has not put a light on since, as far as this app knows. Without the lock: {@link #changing} waits for nobody. */
        private volatile boolean dimmed = true;

        /** {@code log}: a line for each pause and its end. */
        Light(DimHal h, BooleanSupplier blackFrameOff, LongSupplier clock, StateLog log) {
            this.h = h;
            this.blackFrameOff = blackFrameOff;
            this.clock = clock;
            this.log = log;
        }

        /** Why the light is the vendor's own, null when it is not: two or three reads of the vendor, as often as the level of the user is read, or {@code now}. */
        private synchronized String own(boolean now) throws Exception {
            long t = clock.getAsLong();
            if (now || stale || t - ownAt >= CoreLight.LIMITS.userMs) {
                stale = false;                                   // before the read: a change during it is read again
                try {
                    own = h.ownLight();
                } catch (Exception e) {
                    stale = true;
                    throw e;
                }
                ownAt = t;
            }
            return own;
        }

        /** The vendor is about to put a light on: a dim from before is gone then. One that comes meanwhile may stay, so this is said before the call. */
        void changing() { dimmed = false; }

        /** It has: whose light it is has to be read again. */
        void changed() { stale = true; }

        /** The user's level on the scale of the light, a hundred for each of its ten steps, -1 for a value that is none. A light of the vendor's own is the full one. */
        public int user() throws Exception { return own(true) != null ? DynamicLight.FULL : level(); }

        private int level() throws Exception {
            int level = h.lightLevel();
            return level < 0 || level > 10 ? -1 : level * 100;
        }

        public void set(int permille) throws Exception {
            String why = own(false);
            if (why != null) throw new IllegalStateException("no dim: " + why);
            dimmed = true;                                       // before the call: it may have come through whatever it answers
            send(permille);
        }

        private void send(int permille) throws Exception {
            if (!h.userLight(h.lightMode(), Math.max(0, Math.min(DynamicLight.FULL, permille)))) {
                throw new IllegalStateException("setUserLumensModeAndLevel refused " + permille);
            }
        }

        /**
         * The light as it is without the module. Where the vendor has one of its own, it has mostly put it on itself since the last dim, and nothing is sent: this call has
         * no word for the light of the Boost. A dim that is still there gives way to the full light, the most that the call can bring.
         */
        public void restore() throws Exception {
            boolean vendors;
            try {
                vendors = own(true) != null;
            } catch (Exception e) {
                vendors = false;                                 // cannot tell, and the light must not stay low for it
            }
            if (vendors && !dimmed) return;
            int light = vendors ? DynamicLight.FULL : level();
            if (light < 0) throw new IllegalStateException("no level of the user");
            send(light);
            dimmed = false;
        }

        /** Why the light has to stay as it is now, one of the LIGHT_ words of {@link CoreProtocol}, null when a module may dim it. The log has the same word. */
        public String pause() {
            String why = why();
            log.is(why == null ? "the light is free for add-ons" : "add-ons may not dim the light: " + why);
            return why;
        }

        private String why() {
            try {
                if (blackFrameOff.getAsBoolean() || !h.screenOn()) return CoreProtocol.LIGHT_OFF;      // Full frame to black has priority
                if (h.hdrType() != StereoGmpf.HDR_SDR) return CoreProtocol.LIGHT_HDR;
                if (h.format3d() != StereoGmpf.FORMAT_OFF) return CoreProtocol.LIGHT_3D;
                if (GameState.running(h.gameProp())) return CoreProtocol.LIGHT_GAME;
                String own = own(false);
                if (own != null) return own;
                DbleSwitch.Check d = DBLE.check();
                if (d == DbleSwitch.Check.RESTORED) hal.execute(DBLE::retake);       // the vendor re-applied it: off again
                return d == DbleSwitch.Check.PAUSE ? CoreProtocol.LIGHT_DBLE : null;
            } catch (Exception e) {
                return CoreProtocol.LIGHT_UNREAD;                                     // cannot tell: stock light
            }
        }
    }
}
