// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

import org.lumen.aipq.DynamicLight;
import org.lumen.aipq.ThreeDBlack;
import org.lumen.projector.game.GameState;
import org.lumen.projector.hal.StereoGmpf;

import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * The light that a module may dim, only at runtime, and when it has to leave it alone.
 * The light ({@link Light}) is DisplayManager 116 setUserLumensModeAndLevel with bSave 0, with the user's level (7) as the full light and the same call at that level as
 * the way back. The vendor's dynamic black, which a module may hold off beside it, is another matter: the vendor stores that off ({@link DbleSwitch}, {@link DbleLease}).
 *
 * <p>HDR, 3D, the game mode, the light off and a dynamic black that the user turned on against the lease pause the rule of the module. One that the vendor turned on by
 * itself after a new signal or picture mode goes off again.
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

    /** The light of the family: DM 116 runtime only, the user's stored level as the full light. */
    static final class Light {
        private final DimHal h;
        private final BooleanSupplier blackFrameOff;
        private final StateLog log;

        /** {@code log}: a line for each pause and its end. */
        Light(DimHal h, BooleanSupplier blackFrameOff, StateLog log) {
            this.h = h;
            this.blackFrameOff = blackFrameOff;
            this.log = log;
        }

        /** The user's level on the scale of the light, a hundred for each of its ten steps, -1 for a value that is none. */
        public int user() throws Exception {
            int level = h.lightLevel();
            return level < 0 || level > 10 ? -1 : level * 100;
        }

        public void set(int permille) throws Exception {
            if (!h.userLight(h.lightMode(), Math.max(0, Math.min(DynamicLight.FULL, permille)))) {
                throw new IllegalStateException("setUserLumensModeAndLevel refused " + permille);
            }
        }

        public void restore() throws Exception {
            int user = user();
            if (user < 0) throw new IllegalStateException("no level of the user");
            set(user);
        }

        public boolean paused() {
            String why = pause();
            log.is(why == null ? "the light is free for add-ons" : "add-ons may not dim the light: " + why);
            return why != null;
        }

        /** Why the light has to stay the user's now, null when a module may dim it. */
        private String pause() {
            try {
                if (blackFrameOff.getAsBoolean() || !h.screenOn()) return "it is off";      // Full frame to black has priority
                if (h.hdrType() != StereoGmpf.HDR_SDR) return "HDR";
                if (h.format3d() != StereoGmpf.FORMAT_OFF) return "3D";
                if (GameState.running(h.gameProp())) return "game mode";
                DbleSwitch.Check d = DBLE.check();
                if (d == DbleSwitch.Check.RESTORED) hal.execute(DBLE::retake);       // the vendor re-applied it: off again
                return d == DbleSwitch.Check.PAUSE ? "the user has turned DBLE on" : null;
            } catch (Exception e) {
                return "the vendor does not answer";                                  // cannot tell: stock light
            }
        }
    }
}
