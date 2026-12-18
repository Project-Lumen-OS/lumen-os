// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import org.lumen.testkit.Check;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * The option Dynamic laser (beta): the frame stats (FrameStats: letterbox bars, the subtitle band, the bright end, the
 * histogram distance), the curves of the presets, the scene lock (no pumping within a shot, a cut at once, a dissolve
 * followed), the log transitions, the session on a recording light (DynamicLightRun: runtime-only writes, the journal
 * before the first dimmed write, the light back at the option off, a pause, failures, a hung capture, a crash, the
 * floor and the user's light as bounds, the write limits) and the tuning data file.
 * sh vendors/xgimi/modules/lumen-aipq/test/run.sh
 */
public final class DynamicLightTest {
    private static final Check C = new Check("dynamic light");

    /** The level of the brightest 0.05 % (FrameStats.bright): what the ClipGuard module asks Core for (frames.level). */
    private static void brightArea() {
        int[] h = new int[FrameStats.BINS];
        h[2] = 99_960;                              // a dark scene ...
        h[31] = 40;                                 // ... with a highlight of 0.04 %
        FrameStats f = new FrameStats(20, 20, 0, 99, h, 100_000);
        C.eq("0.04 % white: under the 0.05 % DBLE counts, the level is the scene's", 20, f.bright(5));
        h[31] = 60;
        h[2] = 99_940;
        C.eq("0.06 % white: counted, the level is the highlight's", 252, new FrameStats(20, 20, 0, 99, h, 100_000).bright(5));
        C.eq("a flat grey: its own bin", 132, FrameStats.flat(130, 10).bright(5));
        C.eq("an empty scene: 0", 0, new FrameStats(0, 0, 0, 0, new int[FrameStats.BINS], 0).bright(5));
    }

    public static void main(String[] a) throws Exception {
        File data = a.length > 0 ? new File(a[0]) : null;
        stats();
        brightArea();
        curves();
        sceneLock();
        transitions();
        run();
        active();
        tuning(data);
        C.done();
    }

    /** An RGBA8888 frame: rows [0, bar) and [h - bar, h) black, the rest grey {@code luma}, a white bottom band. */
    static ByteBuffer frame(int w, int h, int bar, int luma, int subRows) {
        ByteBuffer b = ByteBuffer.allocate(w * h * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int y = 0; y < h; y++) {
            boolean black = y < bar || y >= h - bar;
            boolean sub = !black && y >= h - bar - subRows;
            int v = black ? 0 : sub ? 255 : luma;
            for (int x = 0; x < w; x++) b.putInt((y * w + x) * 4, 0xff000000 | v << 16 | v << 8 | v);
        }
        return b;
    }

    static void stats() {
        FrameStats s = FrameStats.of(frame(64, 36, 0, 100, 0), 64, 36, 256, 24, 0);
        C.eq("stats: flat grey mean", 100, s.mean);
        C.eq("stats: flat grey bright end", 100, s.high);
        C.eq("stats: no bars top", 0, s.top);
        C.eq("stats: no bars bottom", 35, s.bottom);
        FrameStats lb = FrameStats.of(frame(64, 36, 5, 60, 0), 64, 36, 256, 24, 0);
        C.eq("stats: letterbox top row", 5, lb.top);
        C.eq("stats: letterbox bottom row", 30, lb.bottom);
        C.eq("stats: bars left out of the mean", 60, lb.mean);
        // a dark scene with white subtitles in its bottom band: the band is left out, the scene stays dark
        FrameStats sub = FrameStats.of(frame(64, 36, 4, 40, 3), 64, 36, 256, 24, 120);
        C.eq("stats: subtitle band left out", 40, sub.mean);
        C.eq("stats: subtitle band left out of the bright end", 40, sub.high);
        FrameStats noMask = FrameStats.of(frame(64, 36, 4, 40, 3), 64, 36, 256, 24, 0);
        C.ok("stats: without the band the subtitles count", noMask.mean > 40 && noMask.high == 255);
        FrameStats night = FrameStats.of(frame(64, 40, 0, 12, 0), 64, 40, 256, 24, 0);
        C.eq("stats: a night scene darker than the bar luma is a black scene", 0, night.mean);
        FrameStats capped = FrameStats.of(frame(64, 40, 2, 12, 2), 64, 40, 256, 24, 0);
        C.eq("stats: bars capped at 30 % a side (dark picture stays picture)", 12, capped.top);
        C.eq("stats: the bottom bar ends at the subtitle row", 37, capped.bottom);
        FrameStats black = FrameStats.of(frame(64, 36, 0, 0, 0), 64, 36, 256, 24, 120);
        C.eq("stats: all bars = black scene", 0, black.mean);
        // the bright end: 2 % white pixels in a dark frame
        ByteBuffer hl = frame(100, 10, 0, 10, 0);
        for (int x = 0; x < 20; x++) hl.putInt(x * 4, 0xffffffff);
        FrameStats h = FrameStats.of(hl, 100, 10, 400, 24, 0);
        C.eq("stats: bright end sees a 2 % highlight", 255, h.high);
        C.ok("stats: mean stays dark", h.mean < 20);
        C.eq("stats: luma of white", 255, FrameStats.luma(0xffffffff));
        C.eq("stats: luma of pure green (BT.709)", 182, FrameStats.luma(0xff00ff00));
        C.eq("stats: same frame distance 0", 0, s.distance(s));
        C.eq("stats: black vs grey distance 1000", 1000, black.distance(s));
        C.eq("stats: no previous frame = far", 1000, s.distance(null));
    }

    static void curves() {
        DynamicLight.Preset deep = DynamicLight.Preset.DEEP, subtle = DynamicLight.Preset.SUBTLE;
        C.eq("curve: deep black scene at its floor 0", 0, DynamicLight.target(deep, FrameStats.flat(0, 10)));
        C.eq("curve: subtle black scene at its floor", 450, DynamicLight.target(subtle, FrameStats.flat(0, 10)));
        C.eq("curve: bright scene full", 1000, DynamicLight.target(deep, FrameStats.flat(200, 10)));
        C.eq("curve: at the knee full", 1000, DynamicLight.target(deep, FrameStats.flat(90, 10)));
        int prev = -1;
        boolean mono = true;
        for (int l = 0; l <= 255; l += 5) {
            int v = DynamicLight.target(DynamicLight.Preset.BALANCED, FrameStats.flat(l, 10));
            if (v < prev) mono = false;
            prev = v;
        }
        C.ok("curve: never darker for a brighter scene", mono);
        int sDark = DynamicLight.target(subtle, FrameStats.flat(20, 10));
        int dDark = DynamicLight.target(deep, FrameStats.flat(20, 10));
        C.ok("curve: deep goes lower than subtle on a dark scene", dDark < sDark);
        int[] h = new int[FrameStats.BINS];
        h[1] = 990;
        h[31] = 10;
        FrameStats dark = new FrameStats(12, 255, 0, 9, h, 1000);
        C.eq("curve: a white highlight gets the guard's share through the curve",
                (int) Math.round(1000 * Math.pow(0.35, 1.4)), DynamicLight.target(deep, dark));
        C.ok("curve: highlight guard lifts a dark scene", DynamicLight.target(deep, dark)
                > DynamicLight.target(deep, FrameStats.flat(12, 10)));
        // Dynamic laser 2.2: a night scene with a few bright lights (mean 30, the brightest 1 % at 160) dims clearly
        // (before: 72 % of the light on Balanced, about the stock DBLE's own; now about half), a bright scene stays full
        h = new int[FrameStats.BINS];
        h[3] = 990;
        h[20] = 10;
        FrameStats night = new FrameStats(30, 160, 0, 9, h, 1000);
        int balanced = DynamicLight.target(DynamicLight.Preset.BALANCED, night);
        C.ok("curve: balanced dims a night scene with small highlights to about half (" + balanced + ")",
                balanced >= 450 && balanced <= 560);
        C.ok("curve: balanced keeps a bright scene near full", DynamicLight.target(DynamicLight.Preset.BALANCED,
                FrameStats.flat(110, 10)) >= 950);
        for (DynamicLight.Preset p : DynamicLight.Tuning.DEFAULT.presets) {
            C.ok("curve: " + p.name + " never under the stock DBLE's lowest step on a white highlight (5 %)",
                    DynamicLight.target(p, new FrameStats(5, 255, 0, 9, h, 1000)) >= 50);
        }
    }

    static FrameStats shot(int luma) { return FrameStats.flat(luma, 10); }

    static void sceneLock() {
        DynamicLight r = new DynamicLight(DynamicLight.Tuning.DEFAULT, DynamicLight.Preset.DEEP);
        long now = 0;
        r.frame(shot(40), now);
        int lock = r.locked();
        // flicker within one bin of the histogram (same shot): the lock stays
        boolean held = true;
        for (int i = 0; i < 20; i++) {
            r.frame(shot(i % 2 == 0 ? 41 : 40), now += 100);
            if (r.locked() != lock) held = false;
        }
        C.ok("lock: flicker within a shot does not move the lock", held);
        // a cut to a dark shot: the lock moves at that frame
        r.frame(shot(5), now += 100);
        C.ok("lock: a cut moves the lock at once", r.locked() < lock);
        C.eq("lock: a cut locks the new shot's own level", DynamicLight.target(DynamicLight.Preset.DEEP, shot(5)),
                r.locked());
        // a slow fade (small steps) is a dissolve: followed
        DynamicLight f = new DynamicLight(DynamicLight.Tuning.DEFAULT, DynamicLight.Preset.DEEP);
        int l = 60;
        f.frame(shot(l), 0);
        int start = f.locked();
        for (int i = 1; i <= 12; i++) f.frame(shot(l - 4 * i), 100L * i);
        C.ok("lock: a dissolve is followed", f.locked() < start);
        // a cut to a shot whose level is inside the band still locks that shot's own level
        DynamicLight c = new DynamicLight(DynamicLight.Tuning.DEFAULT, DynamicLight.Preset.DEEP);
        for (int i = 0; i < 10; i++) c.frame(shot(47), 100L * i);
        c.frame(shot(48), 1100);
        C.eq("lock: a cut inside the band locks the new shot", DynamicLight.target(DynamicLight.Preset.DEEP, shot(48)),
                c.locked());
        // a dissolve that stays inside the band is followed as it goes (subtle curve: 780 -> 872)
        DynamicLight d = new DynamicLight(DynamicLight.Tuning.DEFAULT, DynamicLight.Preset.SUBTLE);
        for (int i = 0; i < 10; i++) d.frame(mix(300), 100L * i);
        int before = d.locked();
        for (int i = 1; i <= 4; i++) d.frame(mix(300 + 60 * i), 1000 + 100L * i);
        C.ok("lock: a dissolve inside the band is followed", d.locked() > before);
    }

    static void transitions() {
        DynamicLight r = new DynamicLight(DynamicLight.Tuning.DEFAULT, DynamicLight.Preset.DEEP);
        C.eq("transition: starts at the user's full light", 1000, r.level());
        r.frame(shot(5), 0);
        C.eq("transition: no jump at the first frame", 1000, r.level());
        int after1 = r.frame(shot(5), 1000);
        C.ok("transition: darker within a cut's time on the first change", after1 < 1000);
        // a dissolve (small histogram steps): the light follows faster up than down, on the log scale
        double up = covered(0, 1000), down = covered(1000, 0);
        C.ok("transition: up is faster than down (log scale)", up > down);
        C.ok("transition: a dissolve moves the light", down > 0.05);
        // no cut, no band, no median: the pure time constants, 300 ms of each move on the log scale
        C.ok("transition: 300 ms up covers 1 - e^(-300/450)", Math.abs(timed(100, 900) - (1 - Math.exp(-300.0 / 450))) < 0.03);
        C.ok("transition: 300 ms down covers 1 - e^(-300/850)", Math.abs(timed(900, 100) - (1 - Math.exp(-300.0 / 850))) < 0.03);
        DynamicLight settle = new DynamicLight(DynamicLight.Tuning.DEFAULT, DynamicLight.Preset.DEEP);
        for (int i = 0; i < 80; i++) settle.frame(shot(5), 100L * i);
        C.ok("transition: settles at the dark level",
                Math.abs(settle.level() - DynamicLight.target(DynamicLight.Preset.DEEP, shot(5))) <= 2);
        DynamicLight bright = new DynamicLight(DynamicLight.Tuning.DEFAULT, DynamicLight.Preset.DEEP);
        for (int i = 0; i < 80; i++) bright.frame(shot(200), 100L * i);
        C.eq("transition: settles at full light", 1000, bright.level());
    }

    /** Share of the log distance covered 300 ms after the scene goes from mix(a) to mix(b), with lock and cuts off. */
    static double timed(int a, int b) {
        DynamicLight r = new DynamicLight(DynamicLight.Tuning.parse(List.of("cut_delta 1000", "lock_band 0", "median 1"),
                null), DynamicLight.Preset.DEEP);
        long now = 0;
        for (int i = 0; i < 100; i++) r.frame(mix(a), now += 100);
        double from = Math.log(r.level() + DynamicLight.EPS);
        for (int i = 0; i < 3; i++) r.frame(mix(b), now += 100);
        double to = Math.log(DynamicLight.target(DynamicLight.Preset.DEEP, mix(b)) + DynamicLight.EPS);
        return (Math.log(r.level() + DynamicLight.EPS) - from) / (to - from);
    }

    /** A frame with {@code p} per mille bright pixels (luma 120) and the rest dark (luma 2): one dissolve step. */
    static FrameStats mix(int p) {
        int[] h = new int[FrameStats.BINS];
        h[0] = 1000 - p;
        h[120 >> 3] = p;
        int mean = (p * 120 + (1000 - p) * 2) / 1000;
        return new FrameStats(mean, mean, 0, 9, h, 1000);
    }

    /** Share of the log distance the light covers in a dissolve from p0 to p1 (per mille bright), 10 frames + 3. */
    static double covered(int p0, int p1) {
        DynamicLight r = new DynamicLight(DynamicLight.Tuning.DEFAULT, DynamicLight.Preset.DEEP);
        long now = 0;
        for (int i = 0; i < 80; i++) r.frame(mix(p0), now += 100);
        double from = Math.log(r.level() + DynamicLight.EPS);
        for (int i = 1; i <= 10; i++) r.frame(mix(p0 + (p1 - p0) * i / 10), now += 100);
        for (int i = 0; i < 3; i++) r.frame(mix(p1), now += 100);
        double to = Math.log(DynamicLight.target(DynamicLight.Preset.DEEP, mix(p1)) + DynamicLight.EPS);
        return (Math.log(r.level() + DynamicLight.EPS) - from) / (to - from);
    }

    /** A recording light and journal around a scripted frame source. */
    static class Rig implements DynamicLightRun.Frames, DynamicLightRun.Light, DynamicLightRun.Journal,
            BlackFrameRun.Clock {
        final List<String> calls = new ArrayList<>();
        final List<FrameStats> script = new ArrayList<>();
        int user = 700, index;
        boolean pause, owed, openOk = true;
        long now;

        @Override public boolean open() { calls.add("open"); return openOk; }

        @Override public FrameStats next() { return index < script.size() ? script.get(index++) : null; }

        @Override public void close() { calls.add("close"); }

        @Override public int user() { return user; }

        @Override public void set(int p) { calls.add("set " + p + (owed ? " owed" : "")); }

        @Override public void restore() { calls.add("restore"); }

        @Override public boolean paused() { return pause; }

        @Override public boolean owed() { return owed; }

        @Override public void owe(boolean d) { owed = d; }

        @Override public long now() { return now; }

        @Override public void sleep(long ms) { now += ms; }

        int sets() {
            int n = 0;
            for (String c : calls) if (c.startsWith("set")) n++;
            return n;
        }

        int lastSet() {
            for (int i = calls.size() - 1; i >= 0; i--)
                if (calls.get(i).startsWith("set ")) return Integer.parseInt(calls.get(i).split(" ")[1]);
            return -1;
        }
    }

    static DynamicLightRun run(Rig rig, DynamicLight.Tuning t) {
        return new DynamicLightRun(new DynamicLight(t, DynamicLight.Preset.DEEP), rig, rig, rig, rig, line -> { });
    }

    static void run() {
        Rig rig = new Rig();
        for (int i = 0; i < 40; i++) rig.script.add(shot(3));
        DynamicLightRun r = run(rig, DynamicLight.Tuning.DEFAULT);
        for (int i = 0; i < 40; i++) {
            rig.now += r.step();
        }
        C.ok("run: dims a dark scene", rig.lastSet() >= 0 && rig.lastSet() < 700);
        C.ok("run: never above the user's light", maxSet(rig) <= 700);
        C.ok("run: journal marked before the first dimmed write", firstDimOwed(rig));
        C.ok("run: dimmed = owed", rig.owed);
        C.ok("run: writes limited (fewer than frames)", rig.sets() < 40);
        r.stop(true);
        C.eq("run: option off gives the user's light back", "restore", rig.calls.get(rig.calls.size() - 1));
        // a running session whose capture hangs: the option off gives the light back at once, on the caller's thread
        Rig hang = new Rig() {
            @Override public FrameStats next() {
                java.util.concurrent.locks.LockSupport.parkNanos(2_000_000_000L);
                return null;
            }
        };
        hang.owed = true;
        DynamicLightRun hr = run(hang, DynamicLight.Tuning.DEFAULT);
        hr.start();
        hr.stop(true);
        C.ok("run: option off with a hung capture gives the light back at once",
                hang.calls.contains("restore") && !hang.owed);
        C.ok("run: nothing owed after the restore", !rig.owed);

        // the floor of the family's scale holds even for a deep preset at a very low user light
        Rig low = new Rig();
        low.user = 100;
        for (int i = 0; i < 60; i++) low.script.add(shot(0));
        List<String> rows = new ArrayList<>(List.of("floor 30"));
        DynamicLightRun lr = run(low, DynamicLight.Tuning.parse(rows, null));
        for (int i = 0; i < 60; i++) low.now += lr.step();
        C.ok("run: never under the floor", minSet(low) >= 30);
        // the user's light under the floor: his light wins, never brighter than he set
        Rig tiny = new Rig();
        tiny.user = 20;
        for (int i = 0; i < 20; i++) tiny.script.add(shot(0));
        DynamicLightRun tr = run(tiny, DynamicLight.Tuning.parse(rows, null));
        for (int i = 0; i < 20; i++) tiny.now += tr.step();
        C.ok("run: never above the user's light, also under the floor", maxSet(tiny) <= 20);
        // frames every 20 ms: at most one write per write_ms
        Rig fast = new Rig();
        for (int i = 0; i < 100; i++) fast.script.add(i % 2 == 0 ? shot(3) : shot(200));
        DynamicLightRun fr2 = run(fast, DynamicLight.Tuning.parse(List.of("frame_ms 20", "min_step 1"), null));
        for (int i = 0; i < 100; i++) fast.now += fr2.step();
        C.ok("run: at most one write per write_ms", fast.sets() <= 100 * 20 / DynamicLight.Tuning.DEFAULT.writeMs + 1);

        // a pause (HDR, game, 3D, light off) gives the light back and the rule starts over
        Rig p = new Rig();
        for (int i = 0; i < 50; i++) p.script.add(shot(3));
        DynamicLightRun pr = run(p, DynamicLight.Tuning.DEFAULT);
        for (int i = 0; i < 30; i++) p.now += pr.step();
        p.pause = true;
        p.now += pr.step();
        C.eq("run: a pause gives the light back", "restore", p.calls.get(p.calls.size() - 1));
        int n = p.calls.size();
        for (int i = 0; i < 5; i++) p.now += pr.step();
        C.eq("run: nothing written while paused", n, p.calls.size());
        C.eq("run: rule starts over after a pause", 1000, pr.rule().level());

        // failed captures: after the tuning's errors the light comes back and the session ends
        Rig f = new Rig();
        for (int i = 0; i < 30; i++) f.script.add(shot(3));
        DynamicLightRun fr = run(f, DynamicLight.Tuning.DEFAULT);
        for (int i = 0; i < 30; i++) f.now += fr.step();
        long wait = 0;
        for (int i = 0; i < DynamicLight.Tuning.DEFAULT.errors; i++) wait = fr.step();
        C.ok("run: failures give the light back", f.calls.contains("restore") && !f.owed);
        C.eq("run: then waits retry_ms", (long) DynamicLight.Tuning.DEFAULT.retryMs, wait);
        C.ok("run: and closes the source", f.calls.contains("close"));

        // a hung capture: the watchdog gives the light back after stale_ms
        Rig w = new Rig();
        for (int i = 0; i < 30; i++) w.script.add(shot(3));
        DynamicLightRun wr = run(w, DynamicLight.Tuning.DEFAULT);
        for (int i = 0; i < 30; i++) w.now += wr.step();
        C.ok("run: no watchdog before stale_ms", !wr.watchOnce(w.now + 100));
        C.ok("run: watchdog after stale_ms", wr.watchOnce(w.now + DynamicLight.Tuning.DEFAULT.staleMs + 1));
        C.ok("run: watchdog cleared the journal", !w.owed);

        // a crash of the app: the handler gives the light back, then the next handler runs
        Rig c = new Rig();
        c.owed = true;
        boolean[] next = {false};
        run(c, DynamicLight.Tuning.DEFAULT).onCrash((th, e) -> next[0] = true).uncaughtException(null, new RuntimeException());
        C.ok("run: crash gives the light back", c.calls.contains("restore") && !c.owed);
        C.ok("run: crash reaches the next handler", next[0]);

        // the app's next start or a wake: a marked light comes back, an unmarked one is left alone
        Rig s = new Rig();
        s.owed = true;
        run(s, DynamicLight.Tuning.DEFAULT).restore();
        C.ok("run: restore of a marked light", s.calls.contains("restore") && !s.owed);
        Rig s2 = new Rig();
        run(s2, DynamicLight.Tuning.DEFAULT).restore();
        C.ok("run: nothing to restore = no call", s2.calls.isEmpty());

        // no frame source: nothing written, a retry later
        Rig o = new Rig();
        o.openOk = false;
        long ow = run(o, DynamicLight.Tuning.DEFAULT).step();
        C.eq("run: no source waits retry_ms", (long) DynamicLight.Tuning.DEFAULT.retryMs, ow);
        C.eq("run: no source writes nothing", 0, o.sets());

        // the user changes his light while it runs: the cap follows
        Rig u = new Rig();
        for (int i = 0; i < 80; i++) u.script.add(shot(200));
        DynamicLightRun ur = run(u, DynamicLight.Tuning.DEFAULT);
        for (int i = 0; i < 40; i++) u.now += ur.step();
        u.user = 400;
        for (int i = 0; i < 40; i++) u.now += ur.step();
        C.eq("run: follows the user's new light", 400, u.lastSet());
    }

    static int maxSet(Rig r) {
        int m = -1;
        for (String c : r.calls) if (c.startsWith("set ")) m = Math.max(m, Integer.parseInt(c.split(" ")[1]));
        return m;
    }

    static int minSet(Rig r) {
        int m = Integer.MAX_VALUE;
        for (String c : r.calls) if (c.startsWith("set ")) m = Math.min(m, Integer.parseInt(c.split(" ")[1]));
        return m;
    }

    static boolean firstDimOwed(Rig r) {
        for (String c : r.calls) {
            if (!c.startsWith("set ")) continue;
            int v = Integer.parseInt(c.split(" ")[1]);
            if (v < r.user) return c.endsWith(" owed");
        }
        return false;
    }

    static void tuning(File data) throws Exception {
        List<String> bad = new ArrayList<>();
        DynamicLight.Tuning t = DynamicLight.Tuning.parse(List.of("frame_ms 5", "nope 3", "median x",
                "preset ugly 0 300 120", "preset wide 2000 300 100 500"), bad);
        C.eq("tuning: out of range, unknown, bad number and bad presets named", 5, bad.size());
        C.eq("tuning: defaults kept", DynamicLight.Tuning.DEFAULT.frameMs, t.frameMs);
        C.eq("tuning: built-in presets when none is valid", 4, t.presets.size());
        C.eq("tuning: option 0 is off", null, t.preset(0));
        C.eq("tuning: option 4 = deep", "deep", t.preset(4).name);
        C.eq("tuning: unknown option = off", null, t.preset(9));
        if (data == null) return;
        List<String> problems = new ArrayList<>();
        DynamicLight.Tuning f = DynamicLight.Tuning.parse(Files.readAllLines(data.toPath()), problems);
        C.eq("data: no problems in " + data.getName(), "[]", problems.toString());
        C.eq("data: presets in the menu's order", "subtle balanced aggressive deep", names(f));
        C.eq("data: same as the built-in defaults", java.util.Arrays.toString(DynamicLight.Tuning.DEFAULT.values()),
                java.util.Arrays.toString(f.values()));
        C.eq("data: floor 0 (EBL.md: proven harmless)", 0, f.floor);
        C.eq("data: deep preset floor", 0, f.preset(4).floor);
    }

    static String names(DynamicLight.Tuning t) {
        StringBuilder b = new StringBuilder();
        for (DynamicLight.Preset p : t.presets) b.append(b.length() == 0 ? "" : " ").append(p.name);
        return b.toString();
    }

    /**
     * DynamicLightRun.active: the rule acts only while its session runs AND the family did not pause it at the last frame
     * (HDR, 3D, game, Full frame to black, a DBLE turned on): what the module holds for the rule beside the light (the
     * vendor's dynamic black) follows it, so an HDR event gives DBLE back.
     */
    static void active() throws Exception {
        Rig rig = new Rig();
        for (int i = 0; i < 40; i++) rig.script.add(FrameStats.flat(20, 10));
        Thread test = Thread.currentThread();
        DynamicLightRun.Frames frames = new DynamicLightRun.Frames() {
            @Override public boolean open() throws Exception {
                if (Thread.currentThread() != test) {               // the session's own thread: parked until the stop
                    try {
                        Thread.sleep(Long.MAX_VALUE);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw e;
                    }
                }
                return rig.open();
            }

            @Override public FrameStats next() { return rig.next(); }

            @Override public void close() { rig.close(); }
        };
        DynamicLightRun r = new DynamicLightRun(new DynamicLight(DynamicLight.Tuning.DEFAULT, DynamicLight.Preset.DEEP), frames,
                rig, rig, new BlackFrameRun.Clock() {
                    @Override public long now() { return rig.now; }

                    @Override public void sleep(long ms) throws InterruptedException { Thread.sleep(Long.MAX_VALUE); }
                }, line -> { });
        C.ok("active: not before the start", !r.active());
        r.start();
        C.ok("active: the session runs and nothing paused it", r.active());
        r.step();
        rig.now += 100;
        C.ok("active: a frame without a pause", r.active());
        rig.pause = true;                                           // HDR starts
        r.step();
        rig.now += 100;
        C.ok("active: an HDR event pauses the rule: not active (the module gives DBLE back)", !r.active() && r.running());
        r.step();
        rig.now += 100;
        C.ok("active: still paused on the next frame", !r.active());
        rig.pause = false;                                          // HDR ends
        r.step();
        rig.now += 100;
        C.ok("active: the HDR ends: active again (the module takes DBLE off again)", r.active());
        r.stop(true);
        C.ok("active: stopped: not active", !r.active() && !r.running());
    }
}

