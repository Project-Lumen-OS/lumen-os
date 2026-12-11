// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.aipq.DynamicLight;
import org.lumen.aipq.PictureHold;
import org.lumen.core.ModuleSession;

import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;

/**
 * The X50 family side of the option "Dynamic laser (beta)" (org.lumen.aipq.DynamicLight, one engine;
 * the design notes): the option in the picture store (0 off, 1.. a preset), its session while Android is awake,
 * the frame source shared with Full frame to black (VssLightFrames: one VSS session, one capture per frame) and the light
 * ({@link Light}): DisplayManager 116 setUserLumensModeAndLevel with bSave 0 (runtime only, ebl-1207 the design notes),
 * the user's own level (DM 7) as the full light, back with the same call at that level. The vendor's own dynamic black
 * goes off while the option is on and back to what it was when it goes off (its own RAM mark, so a crash or the next app
 * start gives it back too); HDR, 3D, game mode, the light off and a DBLE someone turned on again pause the rule. The
 * rule is the Lumen Store module's (org.lumen.module.dynamiclight, preinstalled on every MT9681 image,
 * the design notes): it runs in the module's process on frame stats from Lumen Core and dims through
 * Core's light ({@link Light} under LightGovernor: floor, the user's light as ceiling, write rate, lease, kill switch).
 * This class keeps the row, the stored choice, DBLE and when the module may run ({@link ModuleSession}: Core binds it);
 * without the module there is no row and no rule ({@link #served}).
 */
final class X50DynamicLight {
    private X50DynamicLight() {}

    /** A RAM mark of the vendor's dynamic black before the option took it off: "1" on, "0" off, "" none. */
    interface Mark {
        String get();

        void set(String v);
    }

    private static volatile DynamicLight.Option sOption = new DynamicLight.Option(null);
    private static volatile ModuleSession sRun;
    private static volatile DynamicLight.Tuning sTuning = DynamicLight.Tuning.DEFAULT;
    private static volatile Executor sHal;
    private static volatile DimHal sDim;
    private static volatile Mark sDble;
    private static volatile boolean sAwake = true;
    /** True while Lumen Core reports the Store module serving the row (org.lumen.module.dynamiclight). */
    private static volatile boolean sServed;
    /** False until Lumen Core's first answer about the module. */
    private static volatile boolean sKnown;

    /** App start: the store, the tuning (the row's presets), the session; what this option left in this boot comes back. */
    static void install(PictureHold.Store store, DynamicLight.Tuning tuning, ModuleSession run, DimHal dim, Mark dble,
            Executor hal) {
        sOption = new DynamicLight.Option(store);
        sRun = run;
        sTuning = tuning;
        sDim = dim;
        sDble = dble;
        sHal = hal;
        int v = sOption.get();
        hal.execute(() -> {
            run.restore(false);
            if (sTuning.preset(v) == null) dbleBack();          // option off: a DBLE left off by a crash comes back
        });
        if (on() && sAwake) begin(v);
    }

    /** Lumen Core: the module that serves the row is installed (true) or gone (false). */
    static void served(boolean on) {
        boolean first = !sKnown;
        boolean was = sServed;
        sKnown = true;
        sServed = on;
        ModuleSession r = sRun;
        if (r == null || (!first && was == on)) return;
        if (!on) {                                              // module gone: stock light, the stored choice kept
            if (!first) r.stop(true);                           // (Core's first answer: nothing ran yet)
            Executor hal = sHal;
            if (hal != null) hal.execute(X50DynamicLight::dbleBack);
        } else if (on() && sAwake) {
            begin(sOption.get());
        }
    }

    /** True while the module serving the row is installed. */
    static boolean served() { return sServed; }

    /** True while the stored option is a preset and may run. */
    static boolean on() {
        return sServed && sTuning.preset(sOption.get()) != null;
    }

    /** The option's store alone, no session (host tests; null = reads off, takes nothing). */
    static void use(PictureHold.Store store) { sOption = new DynamicLight.Option(store); }

    /** The row: 0 off, 1.. the preset (the tuning's order). */
    static int value() {
        int v = sOption.get();
        return sTuning.preset(v) == null ? 0 : v;
    }

    /** The row's choices: off plus one per preset. */
    static int choices() { return 1 + sTuning.presets.size(); }

    /** The row's token for off (mt9681.menu.json: off, then the presets by name). */
    static final String OFF = "off";

    /** The row's token now: {@link #OFF} or the name of the preset in use (dynamic_light.tsv). */
    static String token() {
        DynamicLight.Preset p = sTuning.preset(value());
        return p == null ? OFF : p.name;
    }

    /** The option value of a row token: 0 for {@link #OFF}, 1.. the preset of that name, -1 for an unknown token. */
    static int choice(String token) {
        if (OFF.equals(token)) return 0;
        for (int i = 0; i < sTuning.presets.size(); i++) if (sTuning.presets.get(i).name.equals(token)) return i + 1;
        return -1;
    }

    /** The row: stored and read back; a preset starts (or retunes) the session, 0 ends it and gives everything back. */
    static boolean option(int v) {
        if (v != 0 && sTuning.preset(v) == null) return false;
        boolean done = sOption.set(v);
        if (!done) return false;
        ModuleSession r = sRun;
        if (r == null) return true;
        if (v == 0) {
            r.stop(true);
            Executor hal = sHal;
            if (hal != null) hal.execute(X50DynamicLight::dbleBack);
        } else if (sAwake && sServed) {
            begin(v);
        }
        return true;
    }

    private static void begin(int v) {
        ModuleSession r = sRun;
        Executor hal = sHal;
        if (r == null) return;
        if (hal != null) hal.execute(X50DynamicLight::dbleOff);
        r.changed(token());                                     // the module reads its preset (and retunes while it runs)
        if (!r.running()) r.start();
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

    /** HdmiSource, right before every source switch: the user's light back, the rule starts over. */
    static void onSourceChange() {
        ModuleSession r = sRun;
        if (r != null && r.running()) r.release("source change");   // the light back now, the module's rule anew
    }

    static void onScreenOff() {
        sAwake = false;
        ModuleSession r = sRun;
        if (r != null) r.stop(false);
    }

    static void onScreenOn() {
        sAwake = true;
        ModuleSession r = sRun;
        Executor hal = sHal;
        if (r == null || hal == null) return;
        hal.execute(r::wake);
        if (on()) r.start();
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
