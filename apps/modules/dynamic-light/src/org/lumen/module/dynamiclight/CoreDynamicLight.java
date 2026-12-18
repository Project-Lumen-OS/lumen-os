// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.dynamiclight;

import java.util.HashMap;
import java.util.Map;

import org.lumen.aipq.DynamicLight;
import org.lumen.aipq.DynamicLightRun;
import org.lumen.aipq.FrameStats;
import org.lumen.moduleapi.CorePort;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.ModuleLink;

/**
 * Dynamic laser on Lumen Core: the rule's frame source and light
 * (org.lumen.aipq.DynamicLightRun, the one engine) as Core calls. Frames: "frames.stats" with this module's bar luma
 * and subtitle band, the numbers of the frame on screen (never the frame). Light: "light.user", "light.dim" (Core clamps
 * to its floor and to the user's own light and limits the rate; a dim it did not apply is a failed write, so the rule
 * gives the light back), "light.back", and "light.state" for the pause (HDR, 3D, game, the light off, the vendor's dynamic
 * black). The journal of a dimmed light lives in Core (its RAM mark and kill switch), so the module's own is memory only.
 * Plain Java: host tests run it against Core itself.
 */
public final class CoreDynamicLight {
    private CoreDynamicLight() {}

    public static final class Frames implements DynamicLightRun.Frames {
        private final ModuleLink link;
        private final DynamicLight.Tuning t;

        public Frames(ModuleLink link, DynamicLight.Tuning t) {
            this.link = link;
            this.t = t;
        }

        @Override public boolean open() { return CorePort.ok(link.call(CoreProtocol.CAP_FRAMES + ".info")); }

        @Override public FrameStats next() {
            Map<String, Object> a = new HashMap<>();
            a.put(CoreProtocol.KEY_BAR, t.barLuma);
            a.put(CoreProtocol.KEY_SUBTITLE, t.subtitle);
            Map<String, Object> r = link.call(CoreProtocol.CAP_FRAMES + ".stats", a);
            if (!CorePort.ok(r) || !(r.get(CoreProtocol.KEY_HIST) instanceof int[])) return null;
            return FrameStats.values(CorePort.i(r, CoreProtocol.KEY_MEAN, 0), CorePort.i(r, CoreProtocol.KEY_HIGH, 0),
                    CorePort.i(r, CoreProtocol.KEY_TOP, 0), CorePort.i(r, CoreProtocol.KEY_BOTTOM, 0),
                    (int[]) r.get(CoreProtocol.KEY_HIST), CorePort.i(r, CoreProtocol.KEY_PIXELS, 0));
        }

        @Override public void close() { link.call(CoreProtocol.CAP_FRAMES + ".close"); }
    }

    public static final class Light implements DynamicLightRun.Light {
        private final ModuleLink link;
        /** The level Core last dimmed to for the rule (per mille of the full scale), -1: the user's own light. */
        private volatile int level = -1;

        public Light(ModuleLink link) { this.link = link; }

        @Override public int user() {
            Map<String, Object> r = link.call(CoreProtocol.CAP_LIGHT + ".user");
            return CorePort.ok(r) ? CorePort.i(r, CoreProtocol.KEY_USER, -1) : -1;
        }

        @Override public void set(int permille) {
            Map<String, Object> r = link.call(CoreProtocol.CAP_LIGHT + ".dim", CoreProtocol.KEY_PERMILLE, permille);
            if (CorePort.ok(r)) level = CorePort.i(r, CoreProtocol.KEY_PERMILLE, permille);
            if (!CorePort.ok(r) || CorePort.b(r, CoreProtocol.KEY_BUSY) || CorePort.b(r, CoreProtocol.KEY_LIMITED)) {
                throw new IllegalStateException("Core did not dim to " + permille + ": " + r);
            }
        }

        /** The picture HUD's text: "DL 420/1000" while the rule holds a dim, "DL USER" on the user's own light. */
        public String hud() {
            int l = level;
            return l >= 0 ? "DL " + l + "/1000" : "DL USER";
        }

        @Override public void restore() {
            level = -1;
            Map<String, Object> r = link.call(CoreProtocol.CAP_LIGHT + ".back");
            if (!CorePort.ok(r)) throw new IllegalStateException("light back: " + r);
        }

        @Override public boolean paused() {
            Map<String, Object> r = link.call(CoreProtocol.CAP_LIGHT + ".state");
            return !CorePort.ok(r) || CorePort.b(r, CoreProtocol.KEY_PAUSED);
        }
    }

    /**
     * The vendor's dynamic black off while the rule ACTS ({@link DynamicLightRun#active}: its session runs and the
     * family did not pause it), through Core's dble lease as its owner (the rule drives the laser itself: another
     * module's off is busy meanwhile); a pause (HDR, 3D, game, Full frame to black, a DBLE turned on) or the end gives it
     * back, so the user's DBLE works wherever the rule does not. Called often: Core is asked on a change and renewed
     * every {@link #RENEW_MS}.
     */
    public static final class DbleHold {
        /** How often a held lease is renewed (Core's lease: 3 s). */
        public static final long RENEW_MS = 1000L;
        private final ModuleLink link;
        private boolean held;
        private long renewAt = Long.MIN_VALUE;

        public DbleHold(ModuleLink link) { this.link = link; }

        /** The rule is {@code active} at {@code now} ms: DBLE off (renewed), or given back once. True while held. */
        public boolean tick(boolean active, long now) {
            if (active) {
                if (!held || now - renewAt >= RENEW_MS) {
                    Map<String, Object> r = link.call(CoreProtocol.CAP_DBLE + ".off", CoreProtocol.KEY_OWNER, 1);
                    held = CorePort.ok(r) && !CorePort.b(r, CoreProtocol.KEY_BUSY);
                    renewAt = now;
                }
            } else if (held) {
                release();
            }
            return held;
        }

        /** DBLE back if held (the rule paused or ended). */
        public void release() {
            if (!held) return;
            link.call(CoreProtocol.CAP_DBLE + ".back");
            held = false;
        }

        public boolean held() { return held; }
    }

    /** The rule's journal: Core keeps the real mark, the module only its memory. */
    public static final class Journal implements DynamicLightRun.Journal {
        private volatile boolean dimmed;

        @Override public boolean owed() { return dimmed; }

        @Override public void owe(boolean d) { dimmed = d; }
    }

    /** The preset the module's own row holds now ("rows.value": the user's choice or the row's default), null when off. */
    public static DynamicLight.Preset preset(ModuleLink link, DynamicLight.Tuning t, String row) {
        Map<String, Object> r = link.call(CoreProtocol.CAP_ROWS + ".value", CoreProtocol.KEY_ID, row);
        Object v = r.get(CoreProtocol.KEY_VALUE);
        return v instanceof String ? byName(t, (String) v) : null;
    }

    public static DynamicLight.Preset byName(DynamicLight.Tuning t, String name) {
        for (DynamicLight.Preset p : t.presets) if (p.name.equals(name)) return p;
        return null;
    }
}
