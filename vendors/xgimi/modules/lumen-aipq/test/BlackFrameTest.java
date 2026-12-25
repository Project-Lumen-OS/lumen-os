// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.aipq;

import org.lumen.testkit.Check;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The option Full frame to black (beta): the rule (BlackFrame) and its sensitivity presets, the session on a recording
 * light and frame source (BlackFrameRun: the watchdog, the light back at the option off, a source change, a crash, a
 * boot, a sleep), the stock frame capture wire (VssWire: every int of captureOneSync's CaptureInfo, the replies, the
 * HardwareBuffer parcel form, the lit pixels of a frame with subtitles and letterbox bars) and the tuning data file.
 * sh vendors/xgimi/modules/lumen-aipq/test/run.sh
 */
public final class BlackFrameTest {
    private static final Check C = new Check("black frame");
    private static final BlackFrame.Act NONE = BlackFrame.Act.NONE, OFF = BlackFrame.Act.OFF, ON = BlackFrame.Act.ON;
    private static final int P = BlackFrame.PICTURE;

    public static void main(String[] a) throws Exception {
        File data = a.length > 0 ? new File(a[0]) : null;
        rule();
        armFirst();
        option();
        tuning(data);
        presets(data);
        session();
        failures();
        usersLightWins();
        sleepAndRestore();
        watchdog();
        optionOffAtOnce();
        sourceChange();
        crash();
        boot();
        wire();
        replies();
        graphicBuffer();
        lit();
        subtitles();
        letterbox();
        formats();
        yuv();
        readAs();
        probe();
        interruptedStop();
        fade();
        C.done();
    }

    private static BlackFrame rule3() { return new BlackFrame(BlackFrame.Tuning.DEFAULT); }

    /** Lumen rule: off at the 3rd black frame in a row, on at the very first frame that is not black. */
    private static void rule() {
        BlackFrame r = rule3();
        C.eq("picture first", NONE, r.frame(P));
        C.eq("1st black", NONE, r.frame(0));
        C.eq("2nd black: noise within the allowance", NONE, r.frame(222));
        C.eq("3rd black: off", OFF, r.frame(0));
        C.ok("rule has it off", r.off());
        C.eq("4th black: stays off, no second off", NONE, r.frame(0));
        C.eq("one lit pixel past the allowance: on at once", ON, r.frame(223));
        C.ok("rule has it on", !r.off());
        C.eq("picture again: nothing", NONE, r.frame(P));
        C.eq("two black then a picture: count starts over", NONE, r.frame(0));
        C.eq("two black", NONE, r.frame(0));
        C.eq("picture breaks the run", NONE, r.frame(P));
        C.eq("1 black after", NONE, r.frame(0));
        C.eq("2 black after", NONE, r.frame(0));
        C.eq("3 black after: off", OFF, r.frame(0));
        C.eq("a picture pixel: on", ON, r.frame(P));
        C.eq("failed capture when on: nothing", NONE, r.frame(-1));
        BlackFrame r2 = new BlackFrame(new BlackFrame.Tuning(BlackFrame.Level.STRICT, 1, 16, 5, 2000, 1500, 9, 640, 360));
        r2.frame(P);
        C.eq("frames 1: the first black frame", OFF, r2.frame(0));
        C.eq("strict: one lit pixel is a picture", ON, r2.frame(1));
        BlackFrame r3 = rule3();
        r3.frame(P);
        r3.frame(0);
        r3.frame(0);
        r3.frame(0);
        C.eq("stop while off: on", ON, r3.stop());
        C.eq("stop again: nothing", NONE, r3.stop());
        C.eq("a failed capture while off: on", ON, offRule().frame(-1));
    }

    private static BlackFrame offRule() {
        BlackFrame r = rule3();
        r.frame(P);
        for (int i = 0; i < 3; i++) r.frame(0);
        return r;
    }

    /** A buffer the hardware never wrote reads black: nothing goes off before a session saw a picture. */
    private static void armFirst() {
        BlackFrame r = rule3();
        for (int i = 0; i < 50; i++) C.eq("black before any picture " + i, NONE, r.frame(0));
        C.eq("picture arms", NONE, r.frame(P));
        r.frame(0);
        r.frame(0);
        C.eq("armed: off", OFF, r.frame(0));
        r.stop();
        for (int i = 0; i < 5; i++) C.eq("new session black " + i, NONE, r.frame(0));
    }

    private static final class Store implements PictureHold.Store {
        final Map<String, Integer> m = new HashMap<>();
        boolean refuse, lose;

        @Override public int get(String key, int none) { return m.getOrDefault(key, none); }

        @Override public boolean put(String key, int value) {
            if (refuse) return false;
            if (lose) return true;
            m.put(key, value);
            return true;
        }
    }

    private static void option() {
        Store s = new Store();
        BlackFrame.Option o = new BlackFrame.Option(s);
        C.ok("option off by default", !o.on());
        C.ok("option on stored", o.set(true));
        C.ok("option reads on", o.on());
        C.eq("stored under its key", 1, s.m.get(BlackFrame.OPTION));
        C.ok("option off stored", o.set(false));
        C.ok("option reads off", !o.on());
        Store lost = new Store();
        lost.lose = true;
        C.ok("a store that says yes but keeps nothing: not taken", !new BlackFrame.Option(lost).set(true));
        s.refuse = true;
        C.ok("a store that refuses: not taken", !o.set(true));
        C.ok("no store: off", !new BlackFrame.Option(null).on() && !new BlackFrame.Option(null).set(true));
        // off by default (2026-12-10 «По дефолту выкл»): nothing stored reads off; the user's stored choice reads
        // as stored by every later Option over the same store (an app start) and nothing else is ever written
        Store user = new Store();
        C.ok("nothing stored (a new install): off", !new BlackFrame.Option(user).on() && user.m.isEmpty());
        C.ok("the user turns it on", new BlackFrame.Option(user).set(true));
        C.ok("the user's ON after an app start: on", new BlackFrame.Option(user).on());
        C.eq("only the user's choice is stored", "{black_frame=1}", String.valueOf(user.m));
    }

    private static void tuning(File data) throws Exception {
        List<String> bad = new ArrayList<>();
        BlackFrame.Tuning d = BlackFrame.Tuning.parse(List.of("# c", "", "frames\t2", "frame_ms 0", "errors 3",
                "retry_ms 500", "stale_ms 900", "point 8", "width 320", "height 180"), bad);
        C.eq("parsed", "2 0 3 500 900 8 320 180", d.frames + " " + d.frameMs + " " + d.errors + " " + d.retryMs + " "
                + d.staleMs + " " + d.point + " " + d.width + " " + d.height);
        C.eq("no problems", 0, bad.size());
        BlackFrame.Tuning e = BlackFrame.Tuning.parse(List.of("frames 0", "stale_ms x", "colour 3", "width 640 1",
                "stale_ms 50"), bad);
        C.eq("bad rows keep the defaults", "3 1500", e.frames + " " + e.staleMs);
        C.eq("each bad row named", 5, bad.size());
        if (data == null) return;
        bad.clear();
        BlackFrame.Tuning f = BlackFrame.Tuning.parse(Files.readAllLines(data.toPath()), bad);
        C.eq("data file: no problems", "[]", bad.toString());
        C.eq("data file: video black, the maintainer's 3 frames", "video_black 3", f.level.name + " " + f.frames);
        C.eq("data file: video with menus and subtitles, 640x360", "9 640 360", f.point + " " + f.width + " " + f.height);
        C.eq("data file: the watchdog at 1.5 s", 1500, f.staleMs);
        C.eq("data file: the fade 300 ms out, 200 ms in, a step per 100 ms", "300 200 100",
                f.fadeOutMs + " " + f.fadeInMs + " " + f.fadeStepMs);
        List<String> fb = new ArrayList<>();
        BlackFrame.Tuning g = BlackFrame.Tuning.parse(List.of("fade_step_ms 50", "fade_out_ms 2000", "fade_in_ms 0"), fb);
        C.eq("a step faster than Core's pace or a fade past 1 s: the defaults; 0 = no rise", "100 300 0 2",
                g.fadeStepMs + " " + g.fadeOutMs + " " + g.fadeInMs + " " + fb.size());
    }

    private static String level(BlackFrame.Level l) { return l.name + " " + l.black + " " + l.noiseMax + " " + l.noisePx; }

    /** The sensitivity presets: data only (the menu has one switch), video black by default. */
    private static void presets(File data) throws Exception {
        BlackFrame.Tuning d = BlackFrame.Tuning.DEFAULT;
        C.eq("default: video black (max RGB 16, about 2000 noise pixels at 1080p)", "video_black 16 64 2000", level(d.level));
        C.eq("allowance at 640x360", 222, d.allowance());
        C.eq("allowance at 1920x1080", 2000, BlackFrame.Level.VIDEO_BLACK.allowance(1920, 1080));
        C.eq("allowance at 3840x2160", 8000, BlackFrame.Level.VIDEO_BLACK.allowance(3840, 2160));
        List<String> bad = new ArrayList<>();
        C.eq("preset strict", "strict 3 3 0", level(BlackFrame.Tuning.parse(List.of("preset strict"), bad).level));
        C.eq("preset balanced", "balanced 8 32 500", level(BlackFrame.Tuning.parse(List.of("preset balanced"), bad).level));
        C.eq("a level of the file's own", "mine 20 80 100",
                level(BlackFrame.Tuning.parse(List.of("level mine 20 80 100", "preset mine"), bad).level));
        C.eq("a file's level replaces a built-in one", "strict 1 1 0",
                level(BlackFrame.Tuning.parse(List.of("level strict 1 1 0", "preset strict"), bad).level));
        C.eq("good preset rows: no problems", "[]", bad.toString());
        BlackFrame.Tuning u = BlackFrame.Tuning.parse(List.of("preset nope", "level x 70 80 1", "level y 10 5 1",
                "level z 1 2", "level Q 1 2 3"), bad);
        C.eq("unknown preset: the default", "video_black", u.level.name);
        C.eq("each bad preset row named", 5, bad.size());
        C.ok("the unknown name in the problem", bad.get(4).contains("nope"));
        C.eq("strict allows nothing", 0, BlackFrame.Level.STRICT.allowance(640, 360));
        if (data == null) return;
        List<String> rows = Files.readAllLines(data.toPath());
        for (BlackFrame.Level l : new BlackFrame.Level[]{BlackFrame.Level.VIDEO_BLACK, BlackFrame.Level.BALANCED,
                BlackFrame.Level.STRICT}) {
            List<String> with = new ArrayList<>(rows);
            with.add("preset " + l.name);
            List<String> b = new ArrayList<>();
            C.eq("data file level " + l.name + " = the built-in one", level(l),
                    level(BlackFrame.Tuning.parse(with, b).level) + (b.isEmpty() ? "" : " " + b));
        }
    }

    /** A recording session: frames from a list, every light call and mark in order. */
    private static final class Rig implements BlackFrameRun.Frames, BlackFrameRun.Light, BlackFrameRun.Owed,
            BlackFrameRun.Clock, BlackFrameRun.Log {
        final List<String> calls = new ArrayList<>();
        final List<Integer> next = new ArrayList<>();
        boolean openOk = true, userOff, owed, lightFails;
        long now;

        @Override public boolean open() {
            calls.add("open");
            return openOk;
        }

        @Override public int next() {
            int v = next.isEmpty() ? -1 : next.remove(0);
            if (v == -2) throw new IllegalStateException("binder died");
            return v;
        }

        @Override public void close() { calls.add("close"); }

        @Override public void off() {
            calls.add("light off");
            if (lightFails) throw new IllegalStateException("vendor");
        }

        @Override public void on() { calls.add("light on"); }

        @Override public boolean userOff() { return userOff; }

        /** The fade's light (-1 by default: no fade, the hard switch every other case here checks). */
        int user = -1;
        boolean dimRefused;

        @Override public int fadeFrom() { return user; }

        @Override public boolean dim(int permille) {
            calls.add((dimRefused ? "dim refused " : "dim ") + permille);
            return !dimRefused;
        }

        @Override public void back() { calls.add("back"); }

        @Override public boolean owed() { return owed; }

        @Override public void owe(boolean off) {
            if (owed != off) calls.add("owe " + off);
            owed = off;
        }

        @Override public long now() { return now; }

        @Override public void sleep(long ms) { now += ms; }

        @Override public void log(String line) { }

        BlackFrameRun run() { return new BlackFrameRun(rule3(), this, this, this, this, this); }

        void frames(int... v) { for (int x : v) next.add(x); }

        /** The watchdog's look at time {@code t}. */
        long watchAt(BlackFrameRun r, long t) {
            now = t;
            return r.watch();
        }

        /** A session with the light off by this option: a picture, then three black frames. */
        BlackFrameRun dark() {
            BlackFrameRun r = run();
            frames(P, 0, 0, 0);
            for (int i = 0; i < 4; i++) r.step();
            return r;
        }
    }

    private static void session() {
        Rig g = new Rig();
        BlackFrameRun r = g.run();
        g.frames(P, 0, 0, 0, 0, P);
        long[] waits = new long[6];
        for (int i = 0; i < 6; i++) waits[i] = r.step();
        C.eq("calls", "[open, owe true, light off, light on, owe false]", g.calls.toString());
        C.eq("every frame at frame_ms", 16L, waits[5]);
        Rig h = new Rig();
        h.openOk = false;
        C.eq("no frame source: retry later", 2000L, h.run().step());
        C.eq("no frame source: nothing on the light", "[open]", h.calls.toString());
    }

    private static void failures() {
        Rig g = new Rig();
        BlackFrameRun r = g.run();
        g.frames(P, 0, 0, 0, -1, -1, -1, -1);
        for (int i = 0; i < 8; i++) r.step();
        C.eq("4 failures while off: the light stays off", "[open, owe true, light off]", g.calls.toString());
        g.frames(-2);
        C.eq("5th failure (an exception): retry", 2000L, r.step());
        C.eq("5 failures: the light back, closed", "[open, owe true, light off, light on, owe false, close]",
                g.calls.toString());
        g.calls.clear();
        g.frames(0, 0, 0, 0);
        for (int i = 0; i < 4; i++) r.step();
        C.eq("new session: black without a picture is nothing", "[open]", g.calls.toString());
        Rig f = new Rig();
        f.lightFails = true;
        f.dark();
        C.eq("light off failed: given back", "[open, owe true, light off, light on, owe false]", f.calls.toString());
    }

    private static void usersLightWins() {
        Rig g = new Rig();
        BlackFrameRun r = g.dark();
        g.userOff = true;
        g.frames(P, 0, 0, 0, 0, P);
        for (int i = 0; i < 6; i++) r.step();
        C.eq("user's Turn off screen: never relit, never off by us", "[open, owe true, light off, owe false]",
                g.calls.toString());
        g.calls.clear();
        r.release("source change");
        r.stop(true);
        g.watchAt(r, 10_000);
        C.eq("under the user's off: no release, stop or watchdog lights it", "[]", g.calls.toString());
        g.userOff = false;
        g.frames(0, 0, 0);
        for (int i = 0; i < 3; i++) r.step();
        C.eq("after the user's light: black is nothing before a picture", "[]", g.calls.toString());
        g.frames(P, 0, 0, 0);
        for (int i = 0; i < 4; i++) r.step();
        C.eq("then a picture arms it again", "[owe true, light off]", g.calls.toString());
    }

    private static void sleepAndRestore() {
        Rig g = new Rig();
        g.owed = true;
        g.run().restore();
        C.eq("restart with the light left off by us: on", "[light on, owe false]", g.calls.toString());
        Rig u = new Rig();
        u.owed = true;
        u.userOff = true;
        u.run().restore();
        C.eq("restore under the user's own off: mark only", "[owe false]", u.calls.toString());
        Rig n = new Rig();
        n.run().restore();
        C.eq("nothing owed: nothing", "[]", n.calls.toString());
        Rig s = new Rig();
        BlackFrameRun r = s.dark();
        s.calls.clear();
        r.stop(false);
        C.eq("sleep: the standby owns the light, the mark stays", "[] true", s.calls + " " + s.owed);
        r.restore();
        C.eq("the wake: on", "[light on, owe false]", s.calls.toString());
    }

    /** A capture that hangs (no frame for stale_ms) while the light is off: the watchdog gives it back at once. */
    private static void watchdog() {
        Rig g = new Rig();
        BlackFrameRun r = g.dark();
        g.calls.clear();
        C.eq("1500 ms without a frame: not yet, looks again in 1 ms", "1 []", g.watchAt(r, 1500) + " " + g.calls);
        C.eq("1501 ms: the light back", "1500 [light on, owe false]", g.watchAt(r, 1501) + " " + g.calls);
        g.calls.clear();
        g.frames(0, 0, 0, 0);
        for (int i = 0; i < 4; i++) r.step();
        C.eq("after the watchdog: black is nothing before a picture", "[]", g.calls.toString());
        g.frames(P, 0, 0, 0);
        for (int i = 0; i < 4; i++) r.step();
        g.calls.clear();
        C.eq("frames coming: the watchdog waits for the rest", "101 []", g.watchAt(r, g.now + 1400) + " " + g.calls);
        g.frames(-1, -1);
        r.step();
        r.step();
        g.watchAt(r, 3101);
        C.eq("failed captures for 1.6 s (fewer than errors): the light back", "[light on, owe false]", g.calls.toString());
        g.calls.clear();
        C.eq("light on: the watchdog does nothing", "1500 []", g.watchAt(r, g.now + 99_999) + " " + g.calls);
        Rig m = new Rig();
        BlackFrameRun rm = m.run();
        m.owed = true;
        m.watchAt(rm, 5000);
        C.eq("a mark left from a failed relight: given back too", "[light on, owe false]", m.calls.toString());
    }

    /** The option off: the light back at once on the caller's thread, a late step of the old session switches nothing. */
    private static void optionOffAtOnce() {
        Rig g = new Rig();
        BlackFrameRun r = g.dark();
        int old = r.session();
        g.calls.clear();
        r.stop(true);
        C.eq("option off: the light back at once", "[light on, owe false]", g.calls.toString());
        g.calls.clear();
        g.frames(P, 0, 0, 0, 0, 0);
        for (int i = 0; i < 6; i++) r.step(old);
        C.eq("a late loop of the stopped session: never off", "[]", g.calls.toString());
        Rig n = new Rig();
        n.run().stop(true);
        C.eq("option off with the light on: nothing", "[]", n.calls.toString());
    }

    /** A source switch (X50InputWindow, right before TV 3): the light back, a picture again before any off. */
    private static void sourceChange() {
        Rig g = new Rig();
        BlackFrameRun r = g.dark();
        g.calls.clear();
        r.release("source change");
        C.eq("source change while off: on", "[light on, owe false]", g.calls.toString());
        g.calls.clear();
        g.frames(0, 0, 0, 0);
        for (int i = 0; i < 4; i++) r.step();
        C.eq("new source black: nothing before a picture", "[]", g.calls.toString());
        r.release("source change");
        C.eq("source change while on: nothing", "[]", g.calls.toString());
    }

    /** The app dies of an uncaught exception: the light back first, then the system's handler. */
    private static void crash() {
        Rig g = new Rig();
        BlackFrameRun r = g.dark();
        g.calls.clear();
        List<String> chained = new ArrayList<>();
        Thread.UncaughtExceptionHandler h = r.onCrash((t, e) -> chained.add(e.getMessage()));
        h.uncaughtException(Thread.currentThread(), new IllegalStateException("boom"));
        C.eq("crash while off: on, then the system's handler", "[light on, owe false] [boom]", g.calls + " " + chained);
        g.calls.clear();
        h.uncaughtException(Thread.currentThread(), new IllegalStateException("again"));
        C.eq("crash while on: no light call", "[] [boom, again]", g.calls + " " + chained);
        Rig n = new Rig();
        n.owed = true;
        n.run().onCrash(null).uncaughtException(Thread.currentThread(), new RuntimeException("x"));
        C.eq("no next handler: the light back all the same", "[light on, owe false]", n.calls.toString());
    }

    /** The first App start of a boot with the option on: the light on once, nothing marked survives a reboot. */
    private static void boot() {
        Rig g = new Rig();
        g.run().restore(true);
        C.eq("boot with the option on: the light on once", "[light on]", g.calls.toString());
        Rig u = new Rig();
        u.userOff = true;
        u.run().restore(true);
        C.eq("boot under the user's own off: nothing", "[]", u.calls.toString());
        Rig n = new Rig();
        n.run().restore(false);
        C.eq("a later start, nothing owed: nothing", "[]", n.calls.toString());
    }
    /** One recording parcel: ints at 4 bytes, longs at 8, the descriptor element as 1 and a marker. */
    private static final class Parcel implements VssWire.Out, VssWire.In {
        final List<String> cells = new ArrayList<>();
        int pos;

        private void put(String v) {
            int i = pos / 4;
            while (cells.size() <= i) cells.add("_");
            cells.set(i, v);
            pos += 4;
        }

        @Override public void i32(int v) { put(Integer.toString(v)); }

        @Override public void i64(long v) {
            put(Long.toString(v));
            put("hi");
        }

        @Override public void fd() {
            put("1");
            put("FD");
        }

        @Override public int pos() { return pos; }

        @Override public void seek(int p) { pos = p; }

        @Override public int i32() { return Integer.parseInt(cells.get((pos += 4) / 4 - 1)); }

        @Override public long i64() {
            long v = Long.parseLong(cells.get(pos / 4));
            pos += 8;
            return v;
        }
    }

    /** captureOneSync's CaptureInfo as the stock proxy writes it (the wire golden of this option). */
    private static void wire() {
        Parcel p = new Parcel();
        VssWire.capture(p, 7, 9, 640, 360, 921600);
        C.eq("captureOneSync arguments: format 6, the stock client's RGBA8888 (bytes R G B A)",
                "[7, 1, 88, 9, 1, 20, 0, 0, 3840, 2160, 640, 360, 6, 0, 0, 1, 20, 1, 1, FD, 0, "
                + "921600, 0, hi]", p.cells.toString());
        C.eq("Lumen asks for the stock client's RGBA8888", VssWire.ABGR8888, VssWire.REQUEST);
    }

    private static Parcel reply(int... v) {
        Parcel p = new Parcel();
        for (int x : v) p.i32(x);
        p.pos = 0;
        return p;
    }

    private static void replies() {
        C.eq("prepare", "[0, 5]", java.util.Arrays.toString(VssWire.prepared(reply(1, 12, 5, 0))));
        C.eq("prepare refused", "[3, 0]", java.util.Arrays.toString(VssWire.prepared(reply(1, 12, 0, 3))));
        C.eq("prepare null", null, VssWire.prepared(reply(0)));
        // CaptureRet {1, size 52, OutputInfo {1, size 40, handle 5, index 2, w 640, h 360, format 8, yAddr, cAddr}, vssRet 0}
        Parcel ok = reply(1, 52, 1, 40, 5, 2, 640, 360, 8, 0, 0, 0, 0, 0);
        C.eq("capture ok", "[0, 640, 360, 8]", java.util.Arrays.toString(VssWire.captured(ok)));
        C.eq("after the reply", 56, ok.pos);
        // the stock 64-bit service: an output info with width, height and format left 0
        Parcel stock = reply(1, 52, 1, 40, 5, 2, 0, 0, 0, 0, 0, 0, 0, 0);
        C.eq("capture of the stock service", "[0, 0, 0, 0]", java.util.Arrays.toString(VssWire.captured(stock)));
        Parcel secure = reply(1, 12, 0, 2);
        C.eq("secure video: no output info", "[2, -1, -1, -1]", java.util.Arrays.toString(VssWire.captured(secure)));
        C.eq("capture null", null, VssWire.captured(reply(0)));
    }

    private static void graphicBuffer() {
        // len 52 (13 ints), 2 descriptors, 'GB01', 640, 360, stride 640, ... then the descriptors
        int[] cells = new int[17];
        cells[0] = 52;
        cells[1] = 2;
        cells[2] = VssWire.GB01;
        cells[3] = 640;
        cells[4] = 360;
        cells[5] = 640;
        Parcel p = reply(cells);
        C.eq("graphic buffer", "[2, 640, 360, 640]", java.util.Arrays.toString(VssWire.graphicBuffer(p)));
        C.eq("at the first descriptor", 8 + 52, p.pos);
        Parcel odd = reply(50, 1, VssWire.GB01, 1, 1, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        VssWire.graphicBuffer(odd);
        C.eq("payload padded to 4", 8 + 52, odd.pos);
        C.eq("not a GraphicBuffer", null, VssWire.graphicBuffer(reply(52, 1, 0x1234, 0, 0, 0)));
        C.eq("no descriptor", null, VssWire.graphicBuffer(reply(52, 0, VssWire.GB01, 0, 0, 0)));
    }


    private static ByteBuffer frame(int w, int h) { return ByteBuffer.allocate(w * h * 4).order(ByteOrder.LITTLE_ENDIAN); }

    /** Fills a rectangle with grey {@code v} (R = G = B), alpha 255. */
    private static void fill(ByteBuffer b, int w, int x0, int y0, int rw, int rh, int v) {
        for (int y = y0; y < y0 + rh; y++)
            for (int x = x0; x < x0 + rw; x++) b.putInt((y * w + x) * 4, 0xff000000 | v << 16 | v << 8 | v);
    }

    private static int lit(ByteBuffer b, int w, int h, BlackFrame.Level l) {
        return VssWire.lit(b, w, h, w * 4, l.black, l.noiseMax, l.allowance(w, h));
    }

    /** The lit pixels of a frame: above black, the scan stops at a picture pixel and past the allowance. */
    private static void lit() {
        int w = 8, h = 4, pitch = w * 4;
        ByteBuffer b = ByteBuffer.allocate(pitch * h).order(ByteOrder.LITTLE_ENDIAN);
        C.eq("all black", 0, VssWire.lit(b, w, h, pitch, 16, 64, 2));
        b.put(pitch * 3 + 7 * 4 + 3, (byte) 255);
        C.eq("alpha is no picture", 0, VssWire.lit(b, w, h, pitch, 16, 64, 2));
        b.put(pitch * 3 + 7 * 4 + 2, (byte) 16);
        C.eq("16 is still black", 0, VssWire.lit(b, w, h, pitch, 16, 64, 2));
        b.put(pitch * 3 + 7 * 4 + 2, (byte) 17);
        C.eq("17 in blue of the last pixel: lit", 1, VssWire.lit(b, w, h, pitch, 16, 64, 2));
        b.put(pitch + 4 + 1, (byte) 64);
        C.eq("64 in green is noise", 2, VssWire.lit(b, w, h, pitch, 16, 64, 2));
        b.put(0, (byte) 30);
        C.eq("past the allowance: allow + 1", 3, VssWire.lit(b, w, h, pitch, 16, 64, 2));
        C.eq("the count stops just past the allowance", 2, VssWire.lit(b, w, h, pitch, 16, 64, 1));
        b.put(pitch + 4 + 1, (byte) 65);
        C.eq("65 in green: a picture", P, VssWire.lit(b, w, h, pitch, 16, 64, 99));
        ByteBuffer pad = ByteBuffer.allocate((pitch + 16) * h).order(ByteOrder.LITTLE_ENDIAN);
        pad.put(pitch + 4, (byte) 255);
        C.eq("bytes past a row's width are not pixels", 0, VssWire.lit(pad, w, h, pitch + 16, 3, 3, 0));
        pad.put((pitch + 16) * 3 + (w - 1) * 4, (byte) 9);
        C.eq("last pixel of the last row", P, VssWire.lit(pad, w, h, pitch + 16, 3, 3, 0));
        C.eq("video black: 9 is black", 0, VssWire.lit(pad, w, h, pitch + 16, 16, 64, 0));
    }

    /** Subtitles over black are a picture under every preset: the light never goes off under them and comes back at once. */
    private static void subtitles() {
        int w = 640, h = 360;
        ByteBuffer f = frame(w, h);
        fill(f, w, 300, 320, 20, 3, 235);                     // one short word, 60 pixels, far under the allowance
        for (BlackFrame.Level l : new BlackFrame.Level[]{BlackFrame.Level.VIDEO_BLACK, BlackFrame.Level.BALANCED,
                BlackFrame.Level.STRICT}) {
            C.eq("subtitle over black, " + l.name + ": a picture", P, lit(f, w, h, l));
        }
        ByteBuffer dot = frame(w, h);
        fill(dot, w, 10, 350, 1, 1, 120);
        C.eq("a single grey subtitle pixel: a picture", P, lit(dot, w, h, BlackFrame.Level.VIDEO_BLACK));
        Rig g = new Rig();
        BlackFrameRun r = g.run();
        int sub = lit(f, w, h, BlackFrame.Level.VIDEO_BLACK), black = lit(frame(w, h), w, h, BlackFrame.Level.VIDEO_BLACK);
        g.frames(sub, sub, sub, sub, sub);
        for (int i = 0; i < 5; i++) r.step();
        C.eq("subtitle frames in a row: the light stays on", "[open]", g.calls.toString());
        g.frames(black, black, black, sub);
        for (int i = 0; i < 3; i++) r.step();
        g.calls.clear();
        r.step();
        C.eq("light off, then a subtitle: on at that very frame", "[light on, owe false]", g.calls.toString());
    }

    /** Letterbox and pillarbox bars: black bars with a picture between them are never a black frame. */
    private static void letterbox() {
        int w = 640, h = 360, bar = 46;                       // 2.39:1 in 16:9: 268 picture rows, 46 black rows each side
        BlackFrame.Level vb = BlackFrame.Level.VIDEO_BLACK;
        BlackFrame rule = rule3();
        ByteBuffer dim = frame(w, h);
        fill(dim, w, 0, bar, w, h - 2 * bar, 17);
        C.ok("bars + a picture one code above black: not black", !rule.black(lit(dim, w, h, vb)));
        ByteBuffer flat = frame(w, h);
        fill(flat, w, 0, bar, w, h - 2 * bar, 16);
        C.ok("bars + a picture at the black level: black", rule.black(lit(flat, w, h, vb)));
        ByteBuffer scene = frame(w, h);
        fill(scene, w, 0, bar, w, h - 2 * bar, 0);
        fill(scene, w, 200, 150, 40, 20, 30);                 // a dark detail of 800 pixels between the bars
        C.ok("bars + a small dark detail past the allowance: not black", !rule.black(lit(scene, w, h, vb)));
        ByteBuffer bright = frame(w, h);
        fill(bright, w, 0, bar, w, 1, 200);
        C.ok("bars + one bright row: not black", !rule.black(lit(bright, w, h, vb)));
        ByteBuffer pillar = frame(w, h);
        fill(pillar, w, 80, 0, w - 160, h, 20);
        C.ok("pillarbox bars + a dark picture: not black", !rule.black(lit(pillar, w, h, vb)));
        ByteBuffer grey = frame(w, h);
        fill(grey, w, 0, 0, w, h, 16);
        fill(grey, w, 0, bar, w, h - 2 * bar, 90);
        C.ok("video black bars (16) + a picture: not black", !rule.black(lit(grey, w, h, vb)));
        ByteBuffer noise = frame(w, h);
        for (int i = 0; i < 200; i++) fill(noise, w, (i * 37) % w, i % bar, 1, 1, 20);
        C.ok("noise in the bars, black between them: black", rule.black(lit(noise, w, h, vb)));
        C.ok("the same noise under strict: not black", !new BlackFrame(new BlackFrame.Tuning(BlackFrame.Level.STRICT, 3, 16,
                5, 2000, 1500, 9, w, h)).black(lit(noise, w, h, BlackFrame.Level.STRICT)));
    }

    /** The bytes of R, G, B and A in memory for each RGB OutputFormat (the name spells the word from its top byte). */
    private static int[] order(int fmt) {
        switch (fmt) {
            case VssWire.ABGR8888: return new int[]{0, 1, 2, 3};
            case VssWire.ARGB8888: return new int[]{2, 1, 0, 3};
            case VssWire.RGBA8888: return new int[]{3, 2, 1, 0};
            default: return new int[]{1, 2, 3, 0};             // BGRA8888: A R G B
        }
    }

    /** A raw frame as the capture writes format {@code fmt}: every pixel R, G, B, alpha 255. */
    private static ByteBuffer raw(int fmt, int w, int h, int r, int g, int b) {
        ByteBuffer f = frame(w, h);
        for (int i = 0; i < w * h; i++) px(f, fmt, w, i % w, i / w, r, g, b);
        return f;
    }

    private static void px(ByteBuffer f, int fmt, int w, int x, int y, int r, int g, int b) {
        int[] o = order(fmt);
        int p = (y * w + x) * 4;
        f.put(p + o[0], (byte) r);
        f.put(p + o[1], (byte) g);
        f.put(p + o[2], (byte) b);
        f.put(p + o[3], (byte) 255);
    }

    private static int lit(ByteBuffer b, int w, int h, VssWire.Layout l, BlackFrame.Level v) {
        return VssWire.lit(b, w, h, w * l.bpp, l, v.black, v.noiseMax, v.allowance(w, h));
    }

    /**
     * Raw frames of every RGB format the capture can write (black in full range 0 and limited 16, near black, noisy
     * black, one coloured subtitle pixel per channel): the same answer in every byte order; and the beta24 bug, the
     * frame of format 8 read as R, G, B, A, where the alpha byte made every frame a picture.
     */
    private static void formats() {
        int w = 640, h = 360;
        BlackFrame.Level vb = BlackFrame.Level.VIDEO_BLACK;
        int allow = vb.allowance(w, h);
        for (int fmt : new int[]{VssWire.ABGR8888, VssWire.ARGB8888, VssWire.RGBA8888, VssWire.BGRA8888}) {
            VssWire.Layout l = VssWire.Layout.of(fmt);
            String n = "format " + fmt + ": ";
            C.eq(n + "full range black", 0, lit(raw(fmt, w, h, 0, 0, 0), w, h, l, vb));
            C.eq(n + "limited range black (16)", 0, lit(raw(fmt, w, h, 16, 16, 16), w, h, l, vb));
            C.eq(n + "near black (17): every pixel lit, the count stops past the allowance", allow + 1,
                    lit(raw(fmt, w, h, 17, 17, 17), w, h, l, vb));
            ByteBuffer noisy = raw(fmt, w, h, 0, 0, 0);
            for (int i = 0; i < allow; i++) px(noisy, fmt, w, (i * 37) % w, (i * 11) % h, 40, 30, 20);
            C.eq(n + "noise up to the allowance: black", allow, lit(noisy, w, h, l, vb));
            px(noisy, fmt, w, 639, 359, 0, 0, 30);
            C.eq(n + "one noise pixel more: not black", allow + 1, lit(noisy, w, h, l, vb));
            int[][] subs = {{235, 0, 0}, {0, 235, 0}, {0, 0, 235}};
            for (int[] s : subs) {
                ByteBuffer sub = raw(fmt, w, h, 0, 0, 0);
                px(sub, fmt, w, 320, 300, s[0], s[1], s[2]);
                C.eq(n + "one subtitle pixel " + java.util.Arrays.toString(s) + ": a picture", P, lit(sub, w, h, l, vb));
            }
            ByteBuffer dark = raw(fmt, w, h, 0, 0, 0);
            for (int y = 0; y < h; y++) px(dark, fmt, w, 5, y, 64, 0, 0);
            C.eq(n + "64 in one channel is noise, never a picture", allow + 1, lit(dark, w, h, l, vb));
        }
        C.eq("beta24: format 8 black read as R G B A is a picture (the alpha byte)", P,
                VssWire.lit(raw(VssWire.RGBA8888, w, h, 0, 0, 0), w, h, w * 4, vb.black, vb.noiseMax, allow));
        C.eq("the asked format read as asked: black", 0,
                VssWire.lit(raw(VssWire.REQUEST, w, h, 0, 0, 0), w, h, w * 4, vb.black, vb.noiseMax, allow));
    }

    /** A raw YUV422 frame of luma {@code y} and neutral chroma 128, Y C Y C or ({@code uyvy}) C Y C Y. */
    private static ByteBuffer yuv(boolean uyvy, int w, int h, int y) {
        ByteBuffer f = ByteBuffer.allocate(w * h * 2).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < w * h; i++) {
            f.put(i * 2 + (uyvy ? 1 : 0), (byte) y);
            f.put(i * 2 + (uyvy ? 0 : 1), (byte) 128);
        }
        return f;
    }

    private static void luma(ByteBuffer f, boolean uyvy, int w, int x, int y, int v) {
        f.put((y * w + x) * 2 + (uyvy ? 1 : 0), (byte) v);
    }

    /**
     * YUV422 frames (what the service writes for a format it does not know): luma only, the chroma neutral, the black
     * of the frame's own range (limited 16, full 0), in both byte orders; read as R, G, B, A the neutral chroma alone
     * is a picture (the tester's guess for beta24).
     */
    private static void yuv() {
        int w = 640, h = 360;
        BlackFrame.Level vb = BlackFrame.Level.VIDEO_BLACK;
        int allow = vb.allowance(w, h);
        VssWire.Layout l = VssWire.Layout.of(VssWire.YUV422);
        C.eq("YUV422: 2 bytes a pixel", 2, l.bpp);
        for (boolean uyvy : new boolean[]{false, true}) {
            String n = (uyvy ? "UYVY" : "YUYV") + ": ";
            C.eq(n + "limited black (Y 16, C 128)", 0, lit(yuv(uyvy, w, h, 16), w, h, l, vb));
            C.eq(n + "full black (Y 0)", 0, lit(yuv(uyvy, w, h, 0), w, h, l, vb));
            C.eq(n + "limited near black (Y 40)", allow + 1, lit(yuv(uyvy, w, h, 40), w, h, l, vb));
            ByteBuffer sub = yuv(uyvy, w, h, 16);
            luma(sub, uyvy, w, 321, 300, 235);
            C.eq(n + "a subtitle pixel (Y 235) on limited black: a picture", P, lit(sub, w, h, l, vb));
            ByteBuffer full = yuv(uyvy, w, h, 0);
            luma(full, uyvy, w, 10, 10, 40);
            C.eq(n + "full range: Y 40 is 40 over its black, lit", 1, lit(full, w, h, l, vb));
            ByteBuffer lim = yuv(uyvy, w, h, 16);
            luma(lim, uyvy, w, 10, 10, 40);
            C.eq(n + "limited range: Y 40 is 24 over its black 16, lit", 1, lit(lim, w, h, l, vb));
            luma(lim, uyvy, w, 11, 10, 32);
            C.eq(n + "limited range: Y 32 is 16 over its black, not lit", 1, lit(lim, w, h, l, vb));
            ByteBuffer low = yuv(uyvy, w, h, 16);
            luma(low, uyvy, w, 0, 0, 2);
            luma(low, uyvy, w, 1, 0, 20);
            C.eq(n + "a code under 16 moves the black down (2): Y 20 is lit", 1, lit(low, w, h, l, vb));
            C.eq(n + "read as R G B A: the neutral chroma is a picture", P,
                    VssWire.lit(yuv(uyvy, w, h, 16), w / 2, h, w * 2, vb.black, vb.noiseMax, allow));
        }
    }

    /** The layout read: as asked, unless the service filled the reply's output info with another known format. */
    private static void readAs() {
        C.eq("the stock reply (no width, no format): as asked", VssWire.ABGR8888,
                VssWire.read(VssWire.ABGR8888, new int[]{0, 0, 0, 0}).format);
        C.eq("no output info: as asked", VssWire.ABGR8888, VssWire.read(VssWire.ABGR8888, new int[]{0, -1, -1, -1}).format);
        C.eq("a filled reply naming YUV422", VssWire.YUV422, VssWire.read(VssWire.ABGR8888, new int[]{0, 640, 360, 0}).format);
        C.eq("a filled reply naming 8", VssWire.RGBA8888, VssWire.read(VssWire.ABGR8888, new int[]{0, 640, 360, 8}).format);
        C.eq("a filled reply naming 2", VssWire.ARGB8888, VssWire.read(VssWire.ABGR8888, new int[]{0, 640, 360, 2}).format);
        C.eq("a filled reply with only a width: as asked", VssWire.ABGR8888,
                VssWire.read(VssWire.ABGR8888, new int[]{0, 640, 0, 0}).format);
        C.eq("a format Lumen cannot read (NV12): as asked", VssWire.ABGR8888,
                VssWire.read(VssWire.ABGR8888, new int[]{0, 640, 360, 5}).format);
        C.eq("a short reply: as asked", VssWire.ABGR8888, VssWire.read(VssWire.ABGR8888, new int[]{0, 640, 360}).format);
        C.eq("NV12 has no layout", null, VssWire.Layout.of(5));
    }

    /** The log line of what the capture delivers: formats, the centre pixel's bytes, each byte's range, the darkest. */
    private static void probe() {
        int w = 4, h = 2;
        ByteBuffer f = raw(VssWire.ABGR8888, w, h, 0, 0, 0);
        px(f, VssWire.ABGR8888, w, 2, 1, 16, 128, 130);
        C.eq("probe of R G B A", "format asked 6, reply 0, read 6 (ABGR8888, bytes R G B A); centre bytes 16 128 130 255; "
                + "byte min..max 0..16 0..128 0..130 255..255; darkest 0",
                VssWire.probe(f, w, h, w * 4, VssWire.Layout.of(VssWire.ABGR8888), VssWire.REQUEST, 0));
        ByteBuffer y = yuv(false, w, h, 16);
        luma(y, false, w, 2, 1, 20);
        C.eq("probe of YUV422", "format asked 6, reply 0, read 0 (YUV422, 2 pixels in 4 bytes); centre bytes 20 128 16 128; "
                + "byte min..max 16..20 128..128 16..16 128..128; darkest 16 (luma at byte 0, black 16)",
                VssWire.probe(y, w, h, w * 2, VssWire.Layout.of(VssWire.YUV422), VssWire.REQUEST, 0));
    }

    /**
     * A stop interrupts the session's thread (the module's sleep, a binder call it was in): the light lock is still
     * taken, no "held past" line, the light comes back under it, and the interrupt is kept for the loop.
     */
    private static void interruptedStop() {
        Rig g = new Rig();
        List<String> lines = new ArrayList<>();
        BlackFrameRun r = new BlackFrameRun(rule3(), g, g, g, g, lines::add);
        g.frames(P, 0, 0, 0);
        for (int i = 0; i < 4; i++) r.step();
        g.calls.clear();
        Thread.currentThread().interrupt();
        r.release("session end");
        boolean kept = Thread.interrupted();
        C.eq("interrupted release: the light back", "[light on, owe false]", g.calls.toString());
        C.ok("interrupted release: the lock taken, no timeout line " + lines, lines.stream().noneMatch(s -> s.contains("held past")));
        C.ok("interrupted release: the interrupt kept for the loop", kept);
        Thread.currentThread().interrupt();
        g.calls.clear();
        g.frames(P, 0, 0, 0);
        for (int i = 0; i < 4; i++) r.step();
        Thread.interrupted();
        C.eq("interrupted steps still switch", "[owe true, light off]", g.calls.toString());
        C.ok("interrupted steps: no timeout line " + lines, lines.stream().noneMatch(s -> s.contains("held past")));
    }

    /** Frames of a fading rig, one per call at the given times (the clock jumps to each). */
    private static void at(Rig g, BlackFrameRun r, long[] times, int... lit) {
        for (int i = 0; i < lit.length; i++) {
            g.now = times[i];
            g.frames(lit[i]);
            r.step();
        }
    }

    /**
     * The fade (2026-12-15): 300 ms out in halving steps then the off, the light on at once at the first picture
     * at the faded level and up in 200 ms to the user's light; a light that does not dim switches hard; every way the
     * light comes back gives a held dim back.
     */
    private static void fade() {
        BlackFrame.Tuning d = BlackFrame.Tuning.DEFAULT;
        C.eq("default fade: 300 ms out, 200 ms in, a step per 100 ms", "300 200 100 3 2",
                d.fadeOutMs + " " + d.fadeInMs + " " + d.fadeStepMs + " " + d.steps(d.fadeOutMs) + " " + d.steps(d.fadeInMs));
        Rig g = new Rig();
        g.user = 1000;
        BlackFrameRun r = g.run();
        at(g, r, new long[] {0, 16, 32, 48}, P, 0, 0, 0);
        C.eq("3rd black: the fade starts, half the light", "[open, dim 500]", g.calls.toString());
        at(g, r, new long[] {64, 100, 148, 200, 248}, 0, 0, 0, 0, 0);
        C.eq("a step per 100 ms, halving", "[open, dim 500, dim 250, dim 125]", g.calls.toString());
        at(g, r, new long[] {300, 348}, 0, 0);
        C.eq("the fade's end: the light off, marked first", "[open, dim 500, dim 250, dim 125, owe true, light off]",
                g.calls.toString());
        g.calls.clear();
        at(g, r, new long[] {400}, P);
        C.eq("first picture: on at once (at the faded level)", "[light on, owe false]", g.calls.toString());
        at(g, r, new long[] {450, 500, 550, 600, 616}, P, P, P, P, P);
        C.eq("then up to the user's light in 200 ms (125 -> 354 -> his own)", "[light on, owe false, dim 354, back]",
                g.calls.toString());

        Rig a = new Rig();
        a.user = 800;
        BlackFrameRun ra = a.run();
        at(a, ra, new long[] {0, 16, 32, 48, 148}, P, 0, 0, 0, 0);
        at(a, ra, new long[] {160}, P);
        at(a, ra, new long[] {260, 360}, P, P);
        C.eq("a picture during the fade: never off, up again from where it was",
                "[open, dim 400, dim 200, dim 400, back]", a.calls.toString());

        Rig b = new Rig();
        b.user = 1000;
        b.dimRefused = true;
        BlackFrameRun rb = b.run();
        at(b, rb, new long[] {0, 16, 32, 48, 64}, P, 0, 0, 0, P);
        C.eq("a dim not taken (Dynamic laser holds the light, Core's pace): the hard switch",
                "[open, dim refused 500, owe true, light off, light on, owe false]", b.calls.toString());

        Rig c = new Rig();
        BlackFrameRun rc = c.run();
        at(c, rc, new long[] {0, 16, 32, 48, 64}, P, 0, 0, 0, P);
        C.eq("no fade now (HDR, 3D, game, the stock DBLE): the hard switch as before",
                "[open, owe true, light off, light on, owe false]", c.calls.toString());

        Rig n = new Rig();
        n.user = 1000;
        BlackFrameRun rn = new BlackFrameRun(new BlackFrame(BlackFrame.Tuning.parse(List.of("fade_out_ms 0"), null)),
                n, n, n, n, n);
        at(n, rn, new long[] {0, 16, 32, 48, 64}, P, 0, 0, 0, P);
        C.eq("fade_out_ms 0: the hard switch", "[open, owe true, light off, light on, owe false]", n.calls.toString());

        Rig o = new Rig();
        o.user = 1000;
        BlackFrameRun ro = o.run();
        at(o, ro, new long[] {0, 16, 32, 48}, P, 0, 0, 0);
        ro.stop(true);
        C.eq("option off during the fade: the user's light back, nothing switched on", "[open, dim 500, back]",
                o.calls.toString());

        Rig s = new Rig();
        s.user = 1000;
        BlackFrameRun rs = s.run();
        at(s, rs, new long[] {0, 16, 32, 48, 148, 248, 348, 448}, P, 0, 0, 0, 0, 0, 0, P);
        s.calls.clear();
        rs.release("source change");
        C.eq("a source change during the rise: the user's light at once", "[back]", s.calls.toString());
        s.calls.clear();
        at(s, rs, new long[] {500, 516, 532, 548, 648, 748, 848, 948}, P, 0, 0, 0, 0, 0, 0, P);
        s.calls.clear();
        s.watchAt(rs, 948 + d.staleMs + 1);
        C.eq("the watchdog during a rise whose frames stopped: the user's light back", "[back]", s.calls.toString());

        Rig u = new Rig();
        u.user = 1000;
        BlackFrameRun ru = u.run();
        at(u, ru, new long[] {0, 16, 32, 48}, P, 0, 0, 0);
        u.userOff = true;
        at(u, ru, new long[] {64}, 0);
        C.eq("the user's own Turn off screen during the fade: his light back, nothing switched",
                "[open, dim 500, back]", u.calls.toString());
    }
}
