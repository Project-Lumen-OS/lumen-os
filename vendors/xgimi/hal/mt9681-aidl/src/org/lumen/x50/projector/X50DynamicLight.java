// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.aipq.DynamicLight;

import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;

/**
 * The X50 family side of Dynamic laser (beta), a Lumen Store module
 * (org.lumen.module.dynamiclight, 2026-12-12: installed from the Store, its own row, installed = on): the light
 * ({@link Light}, DisplayManager 116 setUserLumensModeAndLevel with bSave 0, runtime only, ebl-1207 the design notes; the
 * user's own level, DM 7, as the full light, back with the same call at that level) that Lumen Core's LightGovernor
 * holds for the module, and the vendor's dynamic black off at runtime with its RAM mark ({@link #dbleOff},
 * {@link #dbleBack}: the dble lease the module holds while it runs, this family's module capabilities). HDR, 3D, game mode, the light off
 * and a DBLE someone turned on again pause the rule. No row and no stored choice here: the module declares its row.
 */
final class X50DynamicLight {
    private X50DynamicLight() {}

    /** A RAM mark of the vendor's dynamic black before a module took it off: "1" on, "0" off, "" none. */
    interface Mark {
        String get();

        void set(String v);
    }

    private static volatile DimHal sDim;
    private static volatile Mark sDble;

    /** App start: the HAL and the mark; a DBLE an earlier run left off comes back (the module takes it again). */
    static void install(DimHal dim, Mark dble, Executor hal) {
        sDim = dim;
        sDble = dble;
        hal.execute(X50DynamicLight::dbleBack);
    }

    /** The vendor's dynamic black off, its state marked first (never twice: the first mark is the user's). */
    static void dbleOff() {
        DimHal d = sDim;
        Mark m = sDble;
        if (d == null || m == null) return;
        try {
            boolean on = Sequences.dynamicBlackOn(d.dynamicBlack());
            if (m.get().isEmpty()) m.set(on ? "1" : "0");
            if (on) d.dynamicBlackSet(false);
        } catch (Exception e) {
            // a model without the DBLE row: nothing to take off
        }
    }

    /** The vendor's dynamic black back as it was before the option, then the mark cleared. */
    static void dbleBack() {
        DimHal d = sDim;
        Mark m = sDble;
        if (d == null || m == null || m.get().isEmpty()) return;
        try {
            if ("1".equals(m.get())) d.dynamicBlackSet(true);
            m.set("");
        } catch (Exception e) {
            // stays marked: the next app start tries again
        }
    }

    /** The light of the family: DM 116 runtime only, the user's stored level as the full light. */
    static final class Light {
        private final DimHal h;
        private final BooleanSupplier blackFrameOff;

        Light(DimHal h, BooleanSupplier blackFrameOff) {
            this.h = h;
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
                if (HdmiSequences.gameOn(h.gameProp())) return true;
                return Sequences.dynamicBlackOn(h.dynamicBlack());                    // someone turned DBLE on again
            } catch (Exception e) {
                return true;                                                          // cannot tell: stock light
            }
        }
    }
}
