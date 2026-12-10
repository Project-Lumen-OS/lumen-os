// SPDX-License-Identifier: GPL-3.0-only
// ClipGuard by FenceMan (github.com/peterbiancardi-fenceman/ClipGuard-Media-Player): host test of the Lumen OS port.
package org.lumen.module.clipguard;

import java.util.ArrayList;
import java.util.List;

/** ClipGuard's DBLE model (his measured numbers) and the module's loop on a recording Core. */
public final class ClipGuardTest {
    private static int bad, ok;

    private static void check(String what, boolean c) {
        if (c) ok++;
        else {
            bad++;
            System.out.println("FAIL " + what);
        }
    }

    public static void main(String[] a) throws Exception {
        model();
        cut();
        dark();
        loop();
        System.out.println("ClipGuardTest: " + ok + " ok, " + bad + " failed");
        if (bad > 0) System.exit(1);
    }

    private static final float DT = 1f / 24f;

    private static void model() {
        DbleModel h = new DbleModel(false, DT), l = new DbleModel(true, DT);
        check("High: nothing counted = the laser floor 23 %", Math.abs(h.target(0f) - 0.23f) < 1e-6);
        check("Low: floor 23.5 %", Math.abs(l.target(0f) - 0.235f) < 1e-6);
        check("High: level^2.15", Math.abs(h.target(0.8f) - (float) Math.pow(0.8, 2.15)) < 1e-5);
        check("Low: level^1.08 stays higher on mid content", l.target(0.5f) > h.target(0.5f) + 0.2f);
        check("full level = full laser", h.target(1f) == 1f);
        check("rise shape: his table", DbleModel.shape(0f) == 0f && Math.abs(DbleModel.shape(0.375f) - 0.27f) < 1e-6
                && Math.abs(DbleModel.shape(0.875f) - 0.95f) < 1e-6 && DbleModel.shape(1.5f) == 1f);
    }

    private static void cut() {
        DbleModel m = new DbleModel(false, DT);
        for (int i = 0; i < 24 * 10; i++) m.cut(0.05f, 2f);           // a long dark scene: the laser falls to the floor
        check("dark scene: laser at the floor", Math.abs(m.laser() - 0.23f) < 0.01f);
        boolean first = m.cut(1f, 2f);                                  // a highlight: needs far more than the floor
        check("a highlight in the dark: DBLE off at once", first);
        int held = 1;
        while (m.cut(1f, 2f) && held < 24 * 10) held++;
        check("the window lasts the back time (2 s = 48 frames), got " + held, held >= 47 && held <= 49);
        DbleModel s = new DbleModel(false, DT);
        boolean any = false;
        for (int i = 0; i < 24 * 10; i++) any |= s.cut(0.6f, 2f);       // a steady mid scene: DBLE never needs to go off
        check("a steady scene needs no window", !any || s.laser() >= s.target(0.6f) - 0.01f);
        DbleModel w = new DbleModel(false, DT);
        for (int i = 0; i < 24 * 10; i++) w.cut(0.05f, 2f);
        check("a wobble under the hold is ignored", !w.cut(0.07f, 2f) && Math.abs(w.level() - 0.05f) < 1e-6);
    }

    private static void dark() {
        DbleModel m = new DbleModel(false, DT);
        boolean off = false;
        int frames = 0;
        while (!off && frames < 24 * 10) { off = m.dark(0.8f, 0.25f); frames++; }
        check("bright scene: DBLE off after 3 s (72 frames), got " + frames, frames >= 71 && frames <= 73);
        frames = 0;
        while (off && frames < 24 * 10) { off = m.dark(0.05f, 0.25f); frames++; }
        check("dark again: DBLE on after 1 s (24 frames), got " + frames, frames >= 23 && frames <= 25);
        for (int i = 0; i < 60; i++) m.dark(0.8f, 0.25f);
        boolean stillOn = !m.dark(0.05f, 0.25f);
        check("a bright moment shorter than 3 s keeps DBLE on", stillOn);
    }

    private static final class Rec implements Guard.Core {
        final List<String> calls = new ArrayList<>();
        int level = 10;
        boolean refuse;

        @Override public int level() { return level; }

        @Override public boolean dbleOff() { calls.add("off"); return !refuse; }

        @Override public void dbleBack() { calls.add("back"); }
    }

    private static void loop() throws Exception {
        Rec r = new Rec();
        Guard g = new Guard(r, false, DT);
        check("mode off: no Core call", !g.step(Guard.Mode.OFF) && r.calls.isEmpty());
        for (int i = 0; i < 240; i++) g.step(Guard.Mode.CUT);
        check("dark scene, mode cut: DBLE untouched", r.calls.isEmpty());
        r.level = 255;
        check("a highlight: DBLE off through Core", g.step(Guard.Mode.CUT) && r.calls.equals(List.of("off")));
        g.step(Guard.Mode.CUT);
        check("off renewed while wanted (Core's lease)", r.calls.equals(List.of("off", "off")));
        g.step(Guard.Mode.OFF);
        check("mode off: DBLE back once", r.calls.get(r.calls.size() - 1).equals("back"));
        int n = r.calls.size();
        g.step(Guard.Mode.OFF);
        check("no second back", r.calls.size() == n);
        Rec busy = new Rec();
        busy.refuse = true;
        Guard b = new Guard(busy, false, DT);
        for (int i = 0; i < 240; i++) b.step(Guard.Mode.CUT);
        busy.level = 255;
        check("Core refuses (another option holds DBLE): not counted as off", !b.step(Guard.Mode.CUT));
        b.step(Guard.Mode.OFF);
        check("refused off: no back", !busy.calls.contains("back"));
        Rec gone = new Rec();
        Guard q = new Guard(gone, false, DT);
        for (int i = 0; i < 240; i++) q.step(Guard.Mode.CUT);
        gone.level = 255;
        q.step(Guard.Mode.CUT);
        gone.level = -1;
        for (int i = 0; i < 12; i++) q.step(Guard.Mode.CUT);
        check("no frames for a second: DBLE back", gone.calls.get(gone.calls.size() - 1).equals("back"));
    }
}
