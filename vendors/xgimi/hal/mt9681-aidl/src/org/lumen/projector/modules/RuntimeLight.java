// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.modules;

import org.lumen.aipq.DynamicLight;
import org.lumen.projector.game.GameState;
import org.lumen.projector.picture.PicturePageSequences;

import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;

/**
 * The X50 family side of Dynamic laser (beta), a Lumen Store module
 * (org.lumen.module.dynamiclight, 2026-12-12: installed from the Store, its own row, installed = on): the light
 * ({@link Light}, DisplayManager 116 setUserLumensModeAndLevel with bSave 0, runtime only, the design notes; the
 * user's own level, DM 7, as the full light, back with the same call at that level) that Lumen Core's LightGovernor
 * holds for the module, and the vendor's dynamic black off at runtime with its RAM mark ({@link #dbleOff},
 * {@link #dbleBack}, the family's {@link DbleSwitch}: the dble lease the module holds while its rule is active, this
 * family's module capabilities). HDR, 3D, game mode, the light off and a DBLE the user turned on against the lease pause
 * the rule (and a paused rule gives its DBLE hold back: the user's DBLE works in HDR); a DBLE the vendor re-applied by
 * itself under the lease (a signal or picture mode change) goes off again and the rule goes on. No row and no stored
 * choice here: the module declares its row.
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

            @Override public void set(boolean on) throws Exception { h.dynamicBlackSet(on); }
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

        public int user() throws Exception {
            int level = h.lightLevel();
            return level < 0 || level > 10 ? -1 : level * 100;
        }

        public void set(int permille) throws Exception {
            if (!h.userLight(h.lightMode(), -1, Math.max(0, Math.min(DynamicLight.FULL, permille)))) {
                throw new IllegalStateException("setUserLumensModeAndLevel refused " + permille);
            }
        }

        public void restore() throws Exception {
            int level = h.lightLevel();
            if (level < 0 || level > 10) throw new IllegalStateException("user level " + level);
            if (!h.userLight(h.lightMode(), level, 0)) throw new IllegalStateException("user level refused " + level);
        }

        public boolean paused() {
            try {
                if (blackFrameOff.getAsBoolean() || !h.screenOn()) return true;      // Full frame to black has priority
                if (h.hdrType() != 0 || h.format3d() != 0) return true;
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
