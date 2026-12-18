// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.blackframe;

import java.util.HashMap;
import java.util.Map;

import org.lumen.aipq.BlackFrame;
import org.lumen.aipq.BlackFrameRun;
import org.lumen.moduleapi.CorePort;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.moduleapi.ModuleLink;

/**
 * Turn off light on black frames on Lumen Core: the rule's frame source and light
 * (org.lumen.aipq.BlackFrameRun, the one engine) as Core calls. Frames: "frames.lit" with this module's black level
 * (its own black_frame.tsv), one frame per call from Core's one capture; the answer also says whether the user's own
 * Turn off screen holds the light (no second call per frame). Light: "light.off" / "light.on" under Core's limits; an
 * off Core did not apply (busy, too soon, the user's own off) is a failed off, so the rule gives the light back and waits
 * for a picture. The mark of a light left off lives in Core (its RAM mark and kill switch), so the module's own is in
 * memory only. Plain Java: host tests run it against Core itself.
 */
public final class CoreBlackFrame {
    private CoreBlackFrame() {}

    public static final class Frames implements BlackFrameRun.Frames {
        private final ModuleLink link;
        private final BlackFrame.Tuning t;
        private volatile boolean userOff;

        public Frames(ModuleLink link, BlackFrame.Tuning t) {
            this.link = link;
            this.t = t;
        }

        @Override public boolean open() { return CorePort.ok(link.call(CoreProtocol.CAP_FRAMES + ".info")); }

        @Override public int next() {
            Map<String, Object> a = new HashMap<>();
            a.put(CoreProtocol.KEY_BLACK, t.level.black);
            a.put(CoreProtocol.KEY_NOISE_MAX, t.level.noiseMax);
            a.put(CoreProtocol.KEY_ALLOWANCE, t.allowance());
            Map<String, Object> r = link.call(CoreProtocol.CAP_FRAMES + ".lit", a);
            if (!CorePort.ok(r)) return -1;
            userOff = CorePort.b(r, CoreProtocol.KEY_USER_OFF);
            return CorePort.i(r, CoreProtocol.KEY_LIT, -1);
        }

        @Override public void close() { link.call(CoreProtocol.CAP_FRAMES + ".close"); }

        boolean userOff() { return userOff; }
    }

    public static final class Light implements BlackFrameRun.Light {
        private final ModuleLink link;
        private final Frames frames;

        public Light(ModuleLink link, Frames frames) {
            this.link = link;
            this.frames = frames;
        }

        @Override public void off() {
            Map<String, Object> r = link.call(CoreProtocol.CAP_LIGHT + ".off");
            if (!CorePort.ok(r) || CorePort.b(r, CoreProtocol.KEY_BUSY) || CorePort.b(r, CoreProtocol.KEY_LIMITED)
                    || CorePort.b(r, CoreProtocol.KEY_USER_OFF)) {
                throw new IllegalStateException("Core did not switch the light off: " + r);
            }
        }

        @Override public void on() { link.call(CoreProtocol.CAP_LIGHT + ".on"); }

        @Override public boolean userOff() { return frames.userOff(); }

        /** Core's "light.state" (paused: HDR, 3D, game, the vendor's dynamic black) then "light.user"; -1 = no fade. */
        @Override public int fadeFrom() {
            Map<String, Object> s = link.call(CoreProtocol.CAP_LIGHT + ".state");
            if (!CorePort.ok(s) || CorePort.b(s, CoreProtocol.KEY_PAUSED)) return -1;
            Map<String, Object> u = link.call(CoreProtocol.CAP_LIGHT + ".user");
            return CorePort.ok(u) ? CorePort.i(u, CoreProtocol.KEY_USER, -1) : -1;
        }

        /** Core's "light.dim" under its limits: busy (another module's dim) or limited (its pace) = not taken. */
        @Override public boolean dim(int permille) {
            Map<String, Object> a = new HashMap<>();
            a.put(CoreProtocol.KEY_PERMILLE, permille);
            Map<String, Object> r = link.call(CoreProtocol.CAP_LIGHT + ".dim", a);
            return CorePort.ok(r) && !CorePort.b(r, CoreProtocol.KEY_BUSY) && !CorePort.b(r, CoreProtocol.KEY_LIMITED);
        }

        @Override public void back() { link.call(CoreProtocol.CAP_LIGHT + ".back"); }
    }

    /** The rule's mark: Core keeps the real one (a RAM mark it gives back at a restart), the module only its memory. */
    public static final class Owed implements BlackFrameRun.Owed {
        private volatile boolean off;

        @Override public boolean owed() { return off; }

        @Override public void owe(boolean o) { off = o; }
    }
}
