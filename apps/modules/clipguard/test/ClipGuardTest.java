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
        defaults();
        hisDefaults();
        hold();
        gate();
        perFrame();
        white();
        strength();
        signal();
        busy();
        modelPerFrame();
        oneSwitch();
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

    private static class Rec implements Guard.Core {
        final List<String> calls = new ArrayList<>();
        int level = 10;
        boolean refuse;

        @Override public int level() { return level; }

        @Override public boolean dbleOff() { calls.add("off"); return !refuse; }

        @Override public void dbleBack() { calls.add("back"); }
    }

    /**
     * His current defaults and ranges (ClipGuard Media Player 1.14.0 README "DBLE off at cuts" / "DBLE only in dark
     * scenes", ClipGuardPlex DbleCutBack 0..72 default 32, DbleDarkBelow 5..250 step 5 default 120): a highlight after a
     * dark scene keeps DBLE off for 32 frames of a 24p film (1.3 s, DBLE's own climb), a scene at level 110 still counts
     * as dark (the older port's line 0.25 = 64 took DBLE off there), level 130 takes it off after 3 s.
     */
    private static void hisDefaults() throws Exception {
        check("defaults: back on after 32 frames, dark scene below 120, his ranges and step",
                Guard.BACK_FRAMES == 32 && Guard.BACK_MIN == 0 && Guard.BACK_MAX == 72 && Guard.DARK_BELOW == 120
                        && Guard.DARK_MIN == 5 && Guard.DARK_MAX == 250 && Guard.DARK_STEP == 5);
        Guard d = new Guard(new Rec(), false, DT);
        check("32 frames of a 24p film = 1.33 s", Math.abs(d.backS() - 32f / 24f) < 1e-4);
        check("the dark line is 120 of 255", Math.abs(d.darkLine() - 120f / 255f) < 1e-6);
        d.set(-1, 0);
        check("values clamp to his ranges (low)", Math.abs(d.backS()) < 1e-6 && Math.abs(d.darkLine() - 5f / 255f) < 1e-6);
        d.set(100, 300);
        check("values clamp to his ranges (high)", Math.abs(d.backS() - 72f / 24f) < 1e-4
                && Math.abs(d.darkLine() - 250f / 255f) < 1e-6);
        Rec r = new Rec();
        Guard g = new Guard(r, false, DT);
        for (int i = 0; i < 240; i++) g.step(Guard.Mode.CUT);
        r.level = 255;
        int held = 0;
        while (g.step(Guard.Mode.CUT) && held < 240) held++;
        float s = held * DT;
        check("a cut keeps DBLE off for his 32 frames (" + s + " s)", Math.abs(s - 32f / 24f) <= DT + 1e-4);
        Rec dk = new Rec();
        Guard dg = new Guard(dk, false, DT);
        dk.level = 110;
        boolean off = false;
        for (int i = 0; i < (int) (10f / DT); i++) off |= dg.step(Guard.Mode.DARK);
        check("level 110 is a dark scene: DBLE stays on", !off && dk.calls.isEmpty());
        dk.level = 130;
        int ticks = 0;
        while (!dg.step(Guard.Mode.DARK) && ticks < 240) ticks++;
        // the level DBLE goes by follows a small step slowly (his model), so the 3 s start once it crosses 120
        check("level 130 is not dark: DBLE off after his 3 s (" + ticks * DT + " s)", ticks * DT >= 3f - DT
                && ticks * DT <= 3.3f);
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

    // ---------------------------------------------------------------- his HTPC rules (AVS post 65088479) on the projector

    /** Ms between the frames of a 24 fps film. */
    private static final float FILM_MS = 1000f / 24f;

    /** Frame i of a 24 fps replay, ms. */
    private static long at(int i) { return Math.round(i * FILM_MS); }

    /**
     * The recorded scene of the tests: {APL, peak} per frame, 0..255. 48 dark frames (a night street: APL 18, a lamp at
     * 70), a cut to daylight (APL 140, peak 235) for 48 frames, back to the night for 48.
     */
    private static int[][] cutScene() {
        int[][] f = new int[144][];
        for (int i = 0; i < 144; i++) f[i] = i >= 48 && i < 96 ? new int[] {140, 235} : new int[] {18, 70};
        return f;
    }

    private static void defaults() {
        SceneRules r = new SceneRules();
        check("defaults (his current numbers): both rules off, level 120 on the peak in 5..250 by 5, hold 32 frames in 0..72",
                !r.gateOn && !r.holdOn && !r.any() && r.level == 120 && r.measure == SceneRules.Measure.PEAK
                && r.holdFrames == 32 && SceneRules.LEVEL_MIN == 5 && SceneRules.LEVEL_MAX == 250 && SceneRules.LEVEL_STEP == 5
                && SceneRules.HOLD_MIN == 0 && SceneRules.HOLD_MAX == 72);
        boolean any = false;
        int[][] f = cutScene();
        for (int i = 0; i < f.length; i++) any |= r.frame(f[i][0], f[i][1], at(i));
        check("defaults: the cut scene with both rules off never asks DBLE off", !any);
    }

    private static void hold() {
        SceneRules r = new SceneRules();
        r.holdOn = true; r.holdFrames = 10;
        int[][] f = cutScene();
        boolean early = false;
        for (int i = 0; i < 48; i++) early |= r.frame(f[i][0], f[i][1], at(i));
        check("hold: the dark scene keeps DBLE", !early);
        boolean first = r.frame(f[48][0], f[48][1], at(48));
        check("hold: DBLE off on the first bright frame itself (no look-ahead: the cut frame is the first seen)",
                first && r.cut());
        int held = 1;
        int i = 49;
        while (i < 96 && r.frame(f[i][0], f[i][1], at(i))) { held++; i++; }
        check("hold: off for 10 frames, then back; got " + held, held == 10);
        boolean later = false;
        for (; i < 144; i++) later |= r.frame(f[i][0], f[i][1], at(i));
        check("hold: the rest of the bright scene and the cut back to dark keep DBLE (bright to dark is no cut)", !later);
        SceneRules small = new SceneRules();
        small.holdOn = true; small.holdFrames = 10;
        small.frame(18, 70, 0);
        check("hold: a small rise (APL +10, peak +30) is no cut", !small.frame(28, 100, 42));
        SceneRules again = new SceneRules();
        again.holdOn = true; again.holdFrames = 10;
        again.frame(18, 70, at(0));
        again.frame(140, 235, at(1));                    // a cut
        for (int k = 2; k < 7; k++) again.frame(18, 70, at(k));
        again.frame(140, 235, at(7));                    // a second cut 6 frames later restarts the hold
        int n = 0;
        for (int k = 8; k < 40 && again.frame(140, 235, at(k)); k++) n++;
        check("hold: a cut inside the hold restarts it (9 more after the second cut frame), got " + n, n == 9);
        SceneRules gap = new SceneRules();
        gap.holdOn = true; gap.holdFrames = 10;
        gap.frame(18, 70, 0);
        check("hold: no cut across a gap of over 500 ms without frames (a source change)", !gap.frame(140, 235, 900));
        SceneRules sixty = new SceneRules();
        sixty.holdOn = true; sixty.holdFrames = 10;
        sixty.frameMs = 1000f / 60f;
        sixty.frame(18, 70, 0);
        int s = 0;
        long t = 17;
        while (sixty.frame(140, 235, t) && s < 100) { s++; t += 17; }
        check("hold: 10 frames of a 60 Hz signal = 167 ms, got " + s + " frames", s == 10);
        SceneRules apl = new SceneRules();
        apl.holdOn = true; apl.holdFrames = 10;
        apl.frame(30, 200, 0);
        check("hold: an APL jump of 32 alone is a cut too (the peak was already high)", apl.frame(70, 210, 42));
    }

    private static void gate() {
        SceneRules r = new SceneRules();
        r.gateOn = true; r.level = 205;
        int[][] f = cutScene();
        boolean early = false;
        for (int i = 0; i < 48; i++) early |= r.frame(f[i][0], f[i][1], at(i));
        check("gate: a scene under the level keeps DBLE", !early);
        check("gate: peak 235 >= 205: DBLE off on that frame", r.frame(f[48][0], f[48][1], at(48)));
        boolean all = true;
        int i = 49;
        for (int k = 0; k < 30; k++, i++) all &= r.frame(140, k % 2 == 0 ? 200 : 210, at(i));
        check("gate: a peak wobbling 200..210 around the line keeps DBLE off (hysteresis 16)", all);
        boolean held = true;
        for (int k = 0; k < 23; k++, i++) held &= r.frame(60, 180, at(i));
        check("gate: under 189 for less than a second: still off", held);
        int more = 0;
        while (r.frame(60, 180, at(i)) && more < 48) { more++; i++; }
        check("gate: under 189 for a second (24 frames): DBLE back, got " + (23 + more + 1), more <= 2);
        SceneRules a = new SceneRules();
        a.gateOn = true; a.level = 205;
        a.measure = SceneRules.Measure.APL;
        a.level = 100;
        check("gate on APL: APL 18 under the level 100 keeps DBLE", !a.frame(18, 250, 0));
        check("gate on APL: APL 140 takes DBLE off", a.frame(140, 235, 42));
        SceneRules both = new SceneRules();
        both.gateOn = true; both.level = 205;
        both.holdOn = true; both.holdFrames = 10;
        both.level = 250;
        both.frame(18, 70, 0);
        check("both rules: a cut under the gate level still holds", both.frame(140, 235, 42));
    }

    /** A level 2 Core: frames at 24 a second, each with its number and age; DBLE calls recorded. */
    private static final class Frames extends Rec {
        int[][] scene;
        long started;
        long now;
        boolean level1;
        int white, area = 230400;

        long served = -1;
        boolean afterLast = true;

        @Override public Guard.Frame frame(long after) {
            if (level1) return null;
            if (after != served) afterLast = false;
            int i = (int) ((now - started) / FILM_MS);
            if (i < 0 || i >= scene.length) return null;
            served = i;
            return new Guard.Frame(scene[i][0], scene[i][1], white, area, i, (int) (now - started - at(i)));
        }

        @Override public int level() { return level1 ? 10 : -1; }
    }

    private static void perFrame() throws Exception {
        Frames c = new Frames();
        c.scene = cutScene();
        SceneRules r = new SceneRules();
        r.holdOn = true; r.holdFrames = 10;
        Guard g = new Guard(c, false, DT, r);
        long cutOffAt = -1, backAt = -1;
        for (c.now = 5; c.now < at(144); c.now += 16) {              // ticks 5 ms off the frames: a measurable age
            boolean off = g.tick(Guard.Mode.OFF, c.now);
            if (off && cutOffAt < 0) cutOffAt = c.now;
            if (!off && cutOffAt >= 0 && backAt < 0) backAt = c.now;
        }
        long cut = at(48);
        check("per frame: DBLE off sent within one 16 ms tick of the cut frame, got " + (cutOffAt - cut) + " ms",
                cutOffAt >= cut && cutOffAt - cut <= 16);
        check("per frame: the module's reaction = the frame's age when it sent off, got " + g.reactMs() + " ms",
                g.reactMs() == cutOffAt - cut && g.reactMs() > 0 && g.reactMs() <= 16);
        long heldMs = backAt - cutOffAt;
        check("per frame: back after the hold (10 frames = 417 ms, give or take a tick), got " + heldMs + " ms",
                heldMs >= 400 && heldMs <= 440);
        check("per frame: one off and one back (a frame seen twice is counted once, the lease renewed at most 1/s)",
                c.calls.equals(List.of("off", "back")));
        Frames old = new Frames();
        old.scene = cutScene();
        old.level1 = true;
        SceneRules r1 = new SceneRules();
        r1.holdOn = true; r1.holdFrames = 10;
        Guard g1 = new Guard(old, false, DT, r1);
        for (old.now = 0; old.now < at(144); old.now += 16) g1.tick(Guard.Mode.OFF, old.now);
        check("per frame: a level 1 Core (no per-frame stats): the scene rules do nothing", old.calls.isEmpty());
        Frames stop = new Frames();
        stop.scene = cutScene();
        SceneRules rs = new SceneRules();
        rs.gateOn = true; rs.level = 205;
        Guard gs = new Guard(stop, false, DT, rs);
        for (stop.now = 0; stop.now <= at(50); stop.now += 16) gs.tick(Guard.Mode.OFF, stop.now);
        gs.stop();
        check("per frame: the gate holds DBLE off in the bright scene, stop gives it back",
                stop.calls.equals(List.of("off", "back")));
    }

    /**
     * FenceMan's tiny near-white light (ClipGuard.h 2.49.0, AVS post 65099481): near-white, not warm pixels adding up to
     * 0.02 % of the picture lift the level DBLE goes by to 0.94 on High (laser about 88 %) and to 1.0 on Low.
     */
    private static void white() {
        DbleModel h = new DbleModel(false, DT), l = new DbleModel(true, DT);
        int area = 640 * 360, need = 47;                       // 0.02 % of 640x360 = 46.08 pixels
        check("white: a dark frame without white light goes by its peak", Math.abs(h.level(40, 0, area) - 40 / 255f) < 1e-6);
        check("white: 0.02 % of near-white pixels lift High to 0.94", Math.abs(h.level(40, need, area) - 0.94f) < 1e-6);
        check("white: one pixel fewer lifts nothing", Math.abs(h.level(40, need - 1, area) - 40 / 255f) < 1e-6);
        check("white: Low lifts to 1.0 (not clipped at all)", l.level(40, need, area) == 1f);
        check("white: a brighter peak stays its own", h.level(250, need, area) == 250 / 255f);
        check("white: no area counted, no lift", h.level(40, 5, 0) == 40 / 255f);
        DbleModel m = new DbleModel(false, DT);
        for (int i = 0; i < 24 * 10; i++) m.cut(m.level(20, 0, area), 1.3f);
        boolean off = m.cut(m.level(20, need, area), 1.3f);
        check("white: a tiny white light in a dark scene: the laser DBLE needs is above what it has, DBLE off", off);
        DbleModel k = new DbleModel(false, DT);
        boolean any = false;
        for (int i = 0; i < 24 * 10; i++) any |= k.cut(k.level(230, need, area), 1.3f);
        check("white: a bright scene with white light keeps DBLE's laser up: no window after it settles",
                !k.cut(k.level(230, need, area), 1.3f));
    }

    /** The projector's DBLE strength from Core: Low gives his Low model (higher floor, slower climb), else High. */
    private static void strength() {
        Guard g = new Guard(new Rec(), false, DT);
        check("strength: High until Core says", !g.lowDble());
        g.strength("low");
        check("strength: Core says low: Low model", g.lowDble());
        g.strength("high");
        check("strength: Core says high: High model", !g.lowDble());
        g.strength("");
        check("strength: unknown (an older Core, a DBLE without levels): High", !g.lowDble());
        DbleModel lo = new DbleModel(false, DT);
        lo.low(true);
        check("strength: the Low switch changes the target (level^1.08)", Math.abs(lo.target(0.5f) - (float) Math.pow(0.5, 1.08)) < 1e-5);
    }

    /** The cut window follows the signal Core reads every second: 32 frames of a 24p film = 1.33 s, not 60 Hz's 0.53 s. */
    private static void signal() {
        SceneRules r = new SceneRules();
        Guard g = new Guard(new Rec(), false, DT, r);
        g.signal(60f);
        check("signal: the menu at 60 Hz: 32 frames = 0.53 s", Math.abs(g.backS() - 0.5333f) < 0.001f);
        g.signal(23.976f);
        check("signal: a 24p film started after it: 32 frames = 1.33 s", Math.abs(g.backS() - 1.3347f) < 0.001f);
        g.signal(0f);
        check("signal: unknown: a 24 fps film", Math.abs(g.backS() - 1.3333f) < 0.001f);
        r.holdOn = true;
        r.holdFrames = 32;
        g.signal(23.976f);
        r.frame(10, 20, 0);
        r.frame(10, 200, 42);
        check("signal: the hold at a cut lasts 32 frames of the film (1.33 s)", r.frame(10, 200, 42 + 1300) && !r.frame(10, 200, 42 + 1340));
    }

    /** Core says busy (Dynamic laser holds DBLE as its owner): not off, and asked again only after a second. */
    private static void busy() throws Exception {
        Frames c = new Frames();
        c.scene = cutScene();
        c.refuse = true;
        SceneRules r = new SceneRules();
        r.gateOn = true;
        r.level = 205;
        Guard g = new Guard(c, false, DT, r);
        int asked = 0;
        boolean off = false;
        for (c.now = at(48); c.now < at(48) + 900; c.now += 40) off |= g.tick(Guard.Mode.OFF, c.now);
        asked = c.calls.size();
        check("busy: never counted as off", !off);
        check("busy: asked once in 0.9 s, not every frame, got " + asked, asked == 1);
        c.now = at(48) + 1100;
        g.tick(Guard.Mode.OFF, c.now);
        check("busy: asked again after a second", c.calls.size() == 2);
        c.refuse = false;
        c.now += 1000;
        check("busy: the owner let go: off at the next ask", g.tick(Guard.Mode.OFF, c.now));
    }

    /**
     * MODE on the per-frame loop: the model runs on every new frame at the frames' real time step (Core's pace, here a
     * 24p film), a frame answered twice (an older Core without the wait) is counted once.
     */
    private static void modelPerFrame() throws Exception {
        Frames c = new Frames();
        c.scene = cutScene();
        Guard g = new Guard(c, false, 1f / 12f);
        long offAt = -1, backAt = -1;
        for (c.now = 0; c.now < at(144); c.now += 10) {
            boolean off = g.tick(Guard.Mode.CUT, c.now);
            if (off && offAt < 0) offAt = c.now;
            if (!off && offAt >= 0 && backAt < 0) backAt = c.now;
        }
        long cut = at(48);
        check("per frame model: DBLE off at the cut frame, got " + (offAt - cut) + " ms", offAt >= cut && offAt - cut <= 10);
        long held = backAt - offAt;
        check("per frame model: the window of 32 frames at the film's real time (1.33 s), got " + held + " ms",
                held >= 1290 && held <= 1380);
        check("per frame model: off, its renewal after a second, back: " + c.calls, c.calls.equals(List.of("off", "off", "back")));
        check("per frame model: Core is always asked for the frame after the last one seen", c.afterLast);
        Frames same = new Frames();
        same.scene = cutScene();
        Guard s = new Guard(same, false, 1f / 12f);
        same.now = 0;
        s.tick(Guard.Mode.CUT, 0);
        s.tick(Guard.Mode.CUT, 5);
        check("per frame model: the same frame again is not a new frame", !s.fresh());
    }

    /** 1.4: the screen's one switch: on = the picked rule (FenceMan's highlight rule when none), off = nothing runs. */
    private static void oneSwitch() {
        check("switch off: nothing runs", Guard.Mode.switched(false, Guard.Mode.DARK) == Guard.Mode.OFF);
        check("switch on, nothing picked: the highlight rule", Guard.Mode.switched(true, Guard.Mode.OFF) == Guard.Mode.CUT);
        check("switch on: the highlight rule kept", Guard.Mode.switched(true, Guard.Mode.CUT) == Guard.Mode.CUT);
        check("switch on: the dark scene rule kept", Guard.Mode.switched(true, Guard.Mode.DARK) == Guard.Mode.DARK);
    }
}
