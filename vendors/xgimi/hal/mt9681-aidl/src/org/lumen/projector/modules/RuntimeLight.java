// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

import org.lumen.aipq.DynamicLight;
import org.lumen.projector.game.GameState;
import org.lumen.projector.hal.StereoGmpf;
import org.lumen.projector.picture.PicturePageSequences;

import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;

/**
 * The light that a module may dim, and the vendor's dynamic black that it may hold off, both only at runtime: neither is stored, and the user's own values never change.
 * The light ({@link Light}) is DisplayManager 116 setUserLumensModeAndLevel with bSave 0, with the user's level (7) as the full light and the same call at that level as
 * the way back. The dynamic black goes off with a mark in RAM ({@link #dbleOff}, {@link #dbleBack}, {@link DbleSwitch}) while a module has the lease ({@link DbleLease}).
 *
 * <p>HDR, 3D, the game mode, the light off and a dynamic black that the user turned on against the lease pause the rule of the module. One that the vendor turned on by
 * itself after a new signal or picture mode goes off again.
 */
final class RuntimeLight {
    private RuntimeLight() {}

    /** A RAM mark of the vendor's dynamic black before a module took it off: "1" on, "0" off, "" none. */
    interface Mark extends DbleSwitch.Mark {
    }

    /** The family's DBLE switch under the lease: the HAL's dynamic black, the app's mark. */
    private static final DbleSwitch DBLE = DbleSwitch.SHARED;
    /** The HAL thread: a DBLE the vendor re-applied under a hold goes off again there (DbleSwitch.retake). */
    private static volatile Executor hal = Runnable::run;

    /** App start: the HAL and the mark; a DBLE an earlier run left off comes back (the module takes it again). */
    static void install(DimHal dim, Mark dble, Executor halThread) {
        DBLE.install(dim == null ? null : vendor(dim), dble);
        hal = halThread;
        halThread.execute(RuntimeLight::dbleBack);
    }

    /** The vendor's dynamic black of the HAL (PicturePageSequences.dynamicBlackOn reads it as stock does). */
    private static DbleSwitch.Vendor vendor(DimHal h) {
        return new DbleSwitch.Vendor() {
            @Override public boolean on() throws Exception { return PicturePageSequences.dynamicBlackOn(h.dynamicBlack()); }

            @Override public void set(boolean on) throws Exception {
                // stock goes by the read behind the call, not by its answer: refused is only what both say
                if (!h.dynamicBlackSet(on) && on() != on) throw new IllegalStateException("dynamic black refused " + on);
            }
        };
    }

    /** The vendor's dynamic black off, its state marked first (never twice: the first mark is the user's). */
    static void dbleOff() {
        DBLE.off();
    }

    /** The vendor's dynamic black back as it was before the option, then the mark cleared. */
    static void dbleBack() {
        DBLE.back();
    }

    /** The vendor's dynamic black is not back yet ({@link DbleSwitch#owed}). */
    static boolean dbleOwed() { return DBLE.owed(); }

    /** The light of the family: DM 116 runtime only, the user's stored level as the full light. */
    static final class Light {
        private final DimHal h;
        private final DbleSwitch.Vendor dble;
        private final BooleanSupplier blackFrameOff;

        Light(DimHal h, BooleanSupplier blackFrameOff) {
            this.h = h;
            this.dble = vendor(h);
            this.blackFrameOff = blackFrameOff;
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
            try {
                if (blackFrameOff.getAsBoolean() || !h.screenOn()) return true;      // Full frame to black has priority
                if (h.hdrType() != StereoGmpf.HDR_SDR || h.format3d() != StereoGmpf.FORMAT_OFF) return true;
                if (GameState.running(h.gameProp())) return true;
                DbleSwitch.Check d = DBLE.check(dble);
                if (d == DbleSwitch.Check.RESTORED) hal.execute(DBLE::retake);       // the vendor re-applied it: off again
                return d == DbleSwitch.Check.PAUSE;                                   // the user turned DBLE on
            } catch (Exception e) {
                return true;                                                          // cannot tell: stock light
            }
        }
    }
}
