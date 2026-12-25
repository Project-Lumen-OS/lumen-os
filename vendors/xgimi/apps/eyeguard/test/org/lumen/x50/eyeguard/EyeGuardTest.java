// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

import org.lumen.testkit.Check;

import org.lumen.hal.GmpfHash;
import org.lumen.hal.GmpfModel;
import org.lumen.hal.HalLog;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Host tests of the X50 eye-protection fail-safe (plain Java, no android.jar): Device, NuiState, Enforce (fake HAL),
 * Guard (fake clock) and static checks over src/, res/ and the registry. test/run.sh.
 *   java org.lumen.x50.eyeguard.EyeGuardTest APP_DIR DEVICES_DIR
 */
public final class EyeGuardTest {
    // lumen-testkit (apps/core/lumen-testkit): the counter, the summary line, exit 1 on a failure or when nothing ran
    private static final Check CHECK = new Check("EyeGuardTest");

    private static void ok(String name, boolean cond) {
        CHECK.ok(name, cond);
    }

    public static void main(String[] a) throws Exception {
        device();
        nuiState();
        personCard();
        enforce();
        guard();
        armed();
        detector();
        rs30Detector();
        blankCause();
        detectorRestart();
        handshake();
        enforceBlank();
        enforceRestore();
        guardBlank();
        guardRestore();
        watchScenario();
        logPace();
        coverCard();
        statics(new File(a[0]), new File(a[1]));
        CHECK.done();
    }

    // ------------------------------------------------------------------ LogPace (t10: no ARMED line every second)
    private static void logPace() {
        String armed1 = LogPace.key("ARMED", "boot signal 40 s after the vendor start, 33 -> 2, hd_server2 pid 812 up 12 s");
        String armed2 = LogPace.key("ARMED", "boot signal 40 s after the vendor start, 33 -> 2, hd_server2 pid 812 up 13 s");
        String armedPid = LogPace.key("ARMED", "boot signal 40 s after the vendor start, 33 -> 2, hd_server2 pid 900 up 13 s");
        String not = LogPace.key("NOT_ARMED", "human detection server not running steadily: x");
        ok("logpace: uptime is not part of the state", armed1.equals(armed2));
        ok("logpace: another detector pid is a new state", !armed1.equals(armedPid));
        ok("logpace: kind is part of the state", !LogPace.key("PENDING", "x").equals(LogPace.key("ARMED", "x")));
        LogPace p = new LogPace();
        long t0 = 100_000;
        ok("logpace: first tick logs", p.should(armed1, t0));
        boolean any = false;
        for (int i = 1; i < 60; i++) any |= p.should(LogPace.key("ARMED",
                "boot signal 40 s after the vendor start, 33 -> 2, hd_server2 pid 812 up " + (12 + i) + " s"), t0 + i * 1000L);
        ok("logpace: 59 ticks of the same ARMED state log nothing", !any);
        ok("logpace: heartbeat after 60 s", p.should(armed2, t0 + LogPace.HEARTBEAT_MS));
        ok("logpace: no line right after the heartbeat", !p.should(armed2, t0 + LogPace.HEARTBEAT_MS + 1000));
        ok("logpace: a change logs at once", p.should(not, t0 + LogPace.HEARTBEAT_MS + 2000));
        ok("logpace: back to ARMED logs at once", p.should(armed1, t0 + LogPace.HEARTBEAT_MS + 3000));
        ok("logpace: heartbeat at most every 60 s", LogPace.HEARTBEAT_MS == 60_000);
    }

    // ------------------------------------------------------------------ Device
    private static void device() {
        Fit OWN = Fit.OWN, FOREIGN = Fit.FOREIGN, NONE = Fit.NONE;
        fit("x50", OWN, "g0111", "G0111", "");
        fit("x50 with ro.xgimi.modelname", OWN, "g0111", "G0111", "G0111");
        fit("x50 trimmed", OWN, " g0111\n", "G0111 ", null);
        fit("z9x lumen image (no ro.lumen.device), G0082", NONE, "", "G0082", "G0082");
        fit("z9x image on an x50 (no ro.lumen.device)", NONE, null, "G0111", "");
        fit("hb", NONE, "goat_elegant", "G0130", "");
        fit("play 6", NONE, "play6", "G0058", "");
        fit("x50 image on a z9x: covered", FOREIGN, "g0111", "G0082", "");
        fit("x50 image on an hb: covered", FOREIGN, "g0111", "G0130", "");
        fit("model mismatch: covered", FOREIGN, "g0111", "G0111", "G0082");
        fit("no props", NONE, null, null, null);
        fit("case matters (no family codename)", NONE, "G0111", "g0111", "");
        // the X50 Ultra Max (G0100, image g0100): its own pair only
        fit("x50 ultra max", OWN, "g0100", "G0100", "");
        fit("x50 ultra max with ro.xgimi.modelname", OWN, " g0100\n", "G0100 ", "G0100");
        fit("ultra max image on an ultra", FOREIGN, "g0100", "G0111", "");
        fit("ultra image on an ultra max", FOREIGN, "g0111", "G0100", "");
        fit("ultra max model mismatch", FOREIGN, "g0100", "G0100", "G0111");
        fit("ultra max image on a z9x", FOREIGN, "g0100", "G0082", "");
        fit("z9x image on an ultra max", NONE, "", "G0100", "G0100");
        fit("rs30 ultra max", OWN, "g0155", "G0155", "");
        fit("rs30 ultra max trimmed", OWN, " g0155\n", "G0155 ", "G0155");
        fit("rs30 image on an x50", FOREIGN, "g0155", "G0111", "");
        fit("rs30 image on an ultra max", FOREIGN, "g0155", "G0100", "");
        fit("x50 image on an rs30", FOREIGN, "g0111", "G0155", "");
        fit("ultra max image on an rs30", FOREIGN, "g0100", "G0155", "");
        fit("rs30 model mismatch", FOREIGN, "g0155", "G0155", "G0111");
        fit("rs30 image without a boot model", FOREIGN, "g0155", "", "");
        fit("z9x image on an rs30", NONE, "", "G0155", "G0155");
        fit("z9x codename on an rs30", NONE, "horse_popular", "G0155", "");
        // the TITAN Noir Pro (H0062, image h0062): its own pair only, never the X50 image (ForeignBlank there)
        fit("titan noir pro", OWN, "h0062", "H0062", "");
        fit("titan noir pro trimmed", OWN, " h0062\n", "H0062 ", "H0062");
        fit("x50 image on a titan", FOREIGN, "g0111", "H0062", "");
        fit("ultra max image on a titan", FOREIGN, "g0100", "H0062", "");
        fit("titan image on an x50", FOREIGN, "h0062", "G0111", "");
        fit("titan model mismatch", FOREIGN, "h0062", "H0062", "G0111");
        fit("z9x image on a titan", NONE, "", "H0062", "H0062");
        // the TITAN Noir Max (H0063, image h0063): its own image only, never the Pro's or the Ultra Max's
        fit("titan noir max", OWN, "h0063", "H0063", "");
        fit("titan pro image on a max", FOREIGN, "h0062", "H0063", "");
        // the TITAN Noir (H0061, image h0061): its own image only, never the Pro's or the Max's
        fit("titan noir", OWN, "h0061", "H0061", "");
        fit("titan pro image on a noir", FOREIGN, "h0062", "H0061", "");
        fit("titan noir image on a pro", FOREIGN, "h0061", "H0062", "");
        fit("titan noir image on a max", FOREIGN, "h0061", "H0063", "");
        fit("titan max image on a pro", FOREIGN, "h0063", "H0062", "");
        fit("ultra max image on a titan max", FOREIGN, "g0100", "H0063", "");
        fit("titan max image on an ultra max", FOREIGN, "h0063", "G0100", "");
        ok("family codenames", GmpfModel.isFamilyImage("g0111") && GmpfModel.isFamilyImage(" g0155 ")
                && GmpfModel.isFamilyImage("g0100") && !GmpfModel.isFamilyImage("horse_popular")
                && !GmpfModel.isFamilyImage("") && !GmpfModel.isFamilyImage(null));
        String h64 = GmpfHash.X50, h54 = GmpfHash.X50_V1254, rs = GmpfHash.RS30;
        ok("hash rule per model", GmpfModel.ruleOf("G0111").accepted(h64, "v1.2.64") && GmpfModel.ruleOf("G0100").accepted(h54, "v1.2.54")
                && !GmpfModel.ruleOf("G0111").accepted(h54, "v1.2.64") && GmpfModel.ruleOf(" G0155").accepted(rs, "v1.1.42")
                && !GmpfModel.ruleOf("G0155").accepted(h64, "v1.2.64") && !GmpfModel.ruleOf("G0155").accepted(h54, "v1.2.54")
                && !GmpfModel.ruleOf("G0111").accepted(rs, "v1.1.42") && !GmpfHash.X50.equals(GmpfHash.RS30));
        ok("hash rule of an unknown model accepts nothing", GmpfModel.ruleOf("G0082") == org.lumen.hal.HashRule.NONE
                && GmpfModel.ruleOf(null) == org.lumen.hal.HashRule.NONE && !org.lumen.hal.HashRule.NONE.accepted(h64, "v1.2.64")
                && !org.lumen.hal.HashRule.NONE.accepted(rs, "") && !org.lumen.hal.HashRule.NONE.accepted("", ""));
    }

    private static void fit(String name, Fit want, String lumenDevice, String bootModel, String model) {
        Fit got = Device.fit(lumenDevice, bootModel, model);
        ok(name + ": " + want + " (got " + got + ")", got == want);
    }

    // ------------------------------------------------------------------ NuiState
    private static void kind(String nui, String svc, boolean boot, NuiKind want) {
        NuiState s = NuiState.of(nui, svc, boot);
        ok("NuiState(" + nui + ", " + svc + ", " + boot + ") = " + want + " (got " + s.kind + ")", s.kind == want);
        boolean safe = want == NuiKind.OK || want == NuiKind.PENDING;
        ok("unsafe(" + nui + ", " + svc + ", " + boot + ")", s.unsafe() == !safe);
        ok("eyeFollowAllowed(" + nui + ", " + svc + ", " + boot + ")", s.eyeFollowAllowed() == (want == NuiKind.OK));
    }

    /**
     * The Lumen eye card (2026-12-07, every RS30): the fifo stub's ready state is the card model (no drawer needed,
     * never unsafe, no follow), the card goes up on the stub's 1 and down on its 0, once each, never during a blank, and
     * never on a model with the stock drawer.
     */
    static void personCard() {
        NuiState card = NuiState.of("ok", "", "ready", true), drawer = NuiState.of("ok", "running", "", true);
        ok("card: the stub's ready state is the card model", card.kind == NuiKind.CARD);
        ok("card: no drawer needed (never unsafe)", !card.unsafe() && !NuiState.of("", "", "ready", true).unsafe());
        ok("card: no follow on the card model", !card.eyeFollowAllowed());
        ok("card: the card model is ready as the drawer (a blank may restore on it)", card.ready() && drawer.ready()
                && !NuiState.of("", "", "", true).ready());
        ok("card: a refusing stub is no card model", NuiState.of("ok", "", "refused", true).kind == NuiKind.NOT_RUNNING);
        PersonCard p = new PersonCard();
        ok("card: nothing at start", p.step(card, "", false, false) == null && p.step(card, "0", false, false) == null);
        ok("card: up on 1", Boolean.TRUE.equals(p.step(card, "1", false, false)));
        ok("card: up once", p.step(card, "1", false, false) == null);
        ok("card: down on 0", Boolean.FALSE.equals(p.step(card, "0", false, false)));
        ok("card: down once", p.step(card, "0", false, false) == null);
        ok("card: a blank keeps its own cover", p.step(card, "1", true, false) == null);
        ok("card: after the blank the card comes back", Boolean.TRUE.equals(p.step(card, "1", false, false)));
        ok("card: switched off, the card goes", Boolean.FALSE.equals(p.step(card, "1", false, true))
                && p.step(card, "1", false, true) == null);
        PersonCard x = new PersonCard();
        ok("card: never with the stock drawer", x.step(drawer, "1", false, false) == null && x.step(drawer, "1", false, false) == null);
    }

    private static void nuiState() {
        NuiKind K_OK = NuiKind.OK, PEND = NuiKind.PENDING, MISS = NuiKind.MISSING,
                BAD = NuiKind.BAD, SET = NuiKind.SETUP, DOWN = NuiKind.DOWN,
                NR = NuiKind.NOT_RUNNING, UNK = NuiKind.UNKNOWN;
        for (boolean b : new boolean[] {false, true}) {
            kind("ok", "running", b, K_OK);
            kind("ok", "stopped", b, DOWN);
            kind("down", "stopped", b, DOWN);
            kind("down", "", b, DOWN);
            kind("down", "running", b, DOWN);
            kind("missing", "", b, MISS);
            kind("missing:/system/bin/nativeui", "", b, MISS);
            kind("missing:/system/lib64/xgimi.hardware.gmpf-V1-ndk.so", "", b, MISS);
            kind("bad:/system/bin/nativeui", "", b, BAD);
            kind("bad:tar", "", b, BAD);
            kind("bad:allow", "", b, BAD);
            kind("bad:entry", "", b, BAD);
            kind("target:/system/bin/nativeui", "", b, SET);
            kind("noplaceholder:/system/bin/nativeui", "", b, SET);
            kind("option:/system/bin/nativeui", "", b, SET);
            kind("mount:/system/bin/nativeui", "", b, SET);
            kind("something new", "", b, SET);
            kind("OK", "running", b, SET);
            kind(" ok", "running", b, SET);
            kind("missing", "stopped", b, DOWN);
        }
        kind("ok", "", false, PEND);
        kind("ok", null, false, PEND);
        kind("ok", "", true, NR);
        kind("ok", "restarting", true, NR);
        kind("ok", "restarting", false, PEND);
        kind("", "", false, PEND);
        kind(null, null, false, PEND);
        kind("", "", true, UNK);
        kind(null, "running", true, UNK);
        ok("equals", NuiState.of("ok", "running", true).equals(NuiState.of("ok", "running", false)));
        ok("not equals", !NuiState.of("down", "stopped", true).equals(NuiState.of("down", "", true)));
    }

    // ------------------------------------------------------------------ Enforce
    /** The mode getter and the cover; light = the picture is shown (no cover). */
    static final class FakeHal implements Enforce.Hal {
        final List<String> calls = new ArrayList<>();
        int mode;
        RuntimeException readFails;

        boolean light = true, lightOffReturns = true, lightOffTakes = true;
        RuntimeException lightFails;

        FakeHal(int mode) { this.mode = mode; }

        @Override public boolean pictureShown() {
            calls.add("read");
            if (lightFails != null) throw lightFails;
            return light;
        }

        @Override public boolean coverPicture() {
            calls.add("cover");
            if (lightOffTakes) light = false;
            return lightOffReturns;
        }

        boolean lightBackReturns = true, lightBackTakes = true;
        RuntimeException lightBackFails;

        @Override public boolean uncoverPicture() {
            calls.add("uncover");
            if (lightBackFails != null) throw lightBackFails;
            if (lightBackTakes) light = true;
            return lightBackReturns;
        }

        @Override public int mode() {
            calls.add("127");
            if (readFails != null) throw readFails;
            return mode;
        }
    }

    private static void enforce() {
        ok("SAFE_MODE is 1 (EYE_PROTECT_SAFE_MODE)", Enforce.SAFE_MODE == 1);
        ok("EYE_FOLLOW_MODE is 0 (EYE_PROTECT_DEFAULT_MODE)", Enforce.EYE_FOLLOW_MODE == 0);

        FakeHal h = new FakeHal(0);
        Enforce.Outcome o = Enforce.run(h);
        ok("eye follow -> EYE_FOLLOW, nothing written", o.result == EnforceResult.EYE_FOLLOW
                && h.calls.toString().equals("[127]") && h.mode == 0 && h.light);

        h = new FakeHal(1);
        o = Enforce.run(h);
        ok("full screen chosen -> ALREADY_SAFE", o.result == EnforceResult.ALREADY_SAFE);
        ok("full screen chosen: only one read, nothing written", h.calls.toString().equals("[127]"));

        h = new FakeHal(7);
        o = Enforce.run(h);
        ok("unknown mode 7 -> EYE_FOLLOW (fail closed), mode kept", o.result == EnforceResult.EYE_FOLLOW && h.mode == 7);

        h = new FakeHal(0);
        h.readFails = new IllegalStateException("no service");
        o = Enforce.run(h);
        ok("read fails -> HAL_ERROR", o.result == EnforceResult.HAL_ERROR);
        ok("read fails: nothing else", h.calls.toString().equals("[127]"));
    }

    // ------------------------------------------------------------------ Guard
    private static final NuiState OKS = NuiState.of("ok", "running", true);
    private static final NuiState PEND = NuiState.of("ok", "", false);
    private static final NuiState MISS_EARLY = NuiState.of("missing", "", false);
    private static final NuiState MISS = NuiState.of("missing", "", true);
    private static final NuiState DOWN = NuiState.of("down", "stopped", true);

    private static Enforce.Outcome out(EnforceResult r) { return new Enforce.Outcome(r, "test"); }

    /** Ticks every second from t0 to t1 (exclusive) with state s; returns the steps that did something. */
    private static List<String> run(Guard g, NuiState s, boolean boot, long t0, long t1) {
        List<String> ev = new ArrayList<>();
        for (long t = t0; t < t1; t += 1000) {
            Guard.Step st = g.tick(s, boot, t);
            if (st.check) ev.add("check@" + t);
            if (st.notice != null) ev.add(st.notice + "@" + t + ":" + st.reason.kind);
        }
        return ev;
    }

    /** Ticks from t on until a check starts (at most 1000 ticks); its time, or -1 (a failure). */
    private static long nextCheck(Guard g, NuiState s, boolean boot, long t) {
        for (int i = 0; i < 1000; i++, t += 1000) {
            if (g.tick(s, boot, t).check) return t;
        }
        ok("a check within 1000 s", false);
        return -1;
    }

    private static String note(Guard.Step st) {
        return st.notice == null ? "-" : st.notice + ":" + (st.reason == null ? "null" : st.reason.kind);
    }

    private static void guard() {
        // a. drawer fine: nothing ever
        Guard g = new Guard();
        ok("ok forever: no action", run(g, PEND, false, 0, 10_000).isEmpty() && run(g, OKS, true, 10_000, 600_000).isEmpty());

        // b. drawer missing at boot, the user chose the full-screen mode: check at once, nothing told, rechecks
        g = new Guard();
        Guard.Step st = g.tick(MISS_EARLY, false, 0);
        ok("missing early: check at once, mode only", st.check && !st.blank && st.notice == null);
        ok("busy while the check runs", g.busy());
        ok("no second check while one runs", run(g, MISS_EARLY, false, 1000, 5000).isEmpty());
        st = g.done(out(EnforceResult.ALREADY_SAFE), 5000);
        ok("full screen chosen: silent, no blank", !st.check && st.notice == null && !g.busy() && !g.blanked());
        List<String> ev = run(g, MISS, true, 6000, 70_000);
        ok("recheck 60 s after the result " + ev, ev.equals(List.of("check@65000")));
        st = g.done(out(EnforceResult.ALREADY_SAFE), 65_500);
        ok("recheck: still silent", !st.check && st.notice == null && !g.blanked());

        // c. eye follow while the drawer is missing: blank at once (no write), BLANKED_MASK told after the delay
        g = new Guard();
        st = g.tick(MISS_EARLY, false, 0);
        st = g.done(out(EnforceResult.EYE_FOLLOW), 300);
        ok("eye follow without a mask: blank episode", g.blanked() && st.notice == null);
        st = g.tick(MISS_EARLY, false, 1000);
        ok("eye follow without a mask: blank check at once", st.check && st.blank && !st.restore);
        g.done(new Enforce.Outcome(EnforceResult.SWITCHED, "cover", true), 1100);
        ev = run(g, MISS_EARLY, false, 2000, 20_000);
        ok("not told before boot completed " + ev, ev.isEmpty());
        ev = run(g, MISS, true, 20_000, 31_000);
        ok("BLANKED_MASK told 10 s after boot completed " + ev, ev.equals(List.of("BLANKED_MASK@30000:MISSING")));
        ok("cover wanted while blanked", g.coverWanted());

        // d. the mode cannot be read with the drawer down: blank at once too (fail closed)
        g = new Guard();
        run(g, OKS, true, 0, 60_000);
        st = g.tick(DOWN, true, 60_000);
        ok("nativeui died: check at once", st.check && !st.blank);
        g.done(out(EnforceResult.HAL_ERROR), 60_000);
        st = g.tick(DOWN, true, 61_000);
        ok("mode unreadable without a mask: blank check", g.blanked() && st.check && st.blank);

        // e. blank checks failing: back-off 2 s, 5 s; FAILED after the third failure
        g = new Guard();
        run(g, OKS, true, 0, 60_000);
        g.tick(DOWN, true, 60_000);
        g.done(out(EnforceResult.EYE_FOLLOW), 60_000);
        st = g.tick(DOWN, true, 60_000);
        ok("blank check", st.check && st.blank);
        st = g.done(out(EnforceResult.HAL_ERROR), 60_000);
        ok("first failure: not told", st.notice == null);
        ev = run(g, DOWN, true, 61_000, 63_000);
        ok("retry after 2 s " + ev, ev.equals(List.of("check@62000")));
        st = g.done(out(EnforceResult.HAL_ERROR), 62_000);
        ok("second failure: not told", st.notice == null);
        ev = run(g, DOWN, true, 63_000, 68_000);
        ok("retry after 5 s " + ev, ev.equals(List.of("check@67000")));
        st = g.done(out(EnforceResult.NOT_ACCEPTED), 67_000);
        ok("third failure: FAILED told " + note(st), "FAILED:DOWN".equals(note(st)));
        ok("failed cover: not wanted for the relaunch yet", !g.coverWanted());
        ev = run(g, DOWN, true, 68_000, 78_000);
        ok("retry after 10 s " + ev, ev.equals(List.of("check@77000")));
        st = g.done(out(EnforceResult.SWITCHED), 77_000);
        ok("cover finally on: BLANKED_MASK told " + note(st), "BLANKED_MASK:DOWN".equals(note(st)));

        // f. stuck check: FAILED after 15 s, no second call
        g = new Guard();
        run(g, OKS, true, 0, 20_000);
        g.tick(DOWN, true, 20_000);
        g.done(out(EnforceResult.EYE_FOLLOW), 20_000);
        st = g.tick(DOWN, true, 20_000);
        ok("stuck: blank check", st.check && st.blank);
        ev = run(g, DOWN, true, 21_000, 40_000);
        ok("stuck: FAILED at 35 s, no other check " + ev, ev.equals(List.of("FAILED@35000:DOWN")));

        // g. pending states never act; the drawer back ends a drawer-only episode
        g = new Guard();
        ok("pending: nothing", run(g, PEND, false, 0, 30_000).isEmpty());
        g = new Guard();
        g.tick(MISS, true, 0);
        g.done(out(EnforceResult.ALREADY_SAFE), 100);
        ok("drawer back: no checks any more", run(g, OKS, true, 1000, 200_000).isEmpty());
    }

    // ------------------------------------------------------------------ static checks
    private static String read(File f) throws Exception {
        return Check.read(f);
    }

    private static int count(String s, String what) {
        return Check.count(s, what);
    }

    // ------------------------------------------------------------------ Armed
    private static final String START = "4000000000";   // ro.boottime.xgimi_middle: 4 s, in ns

    // ------------------------------------------------------------------ Detector (hd_server2, t7 lesson)
    private static Detector.Track track(long[] times, String[] svc, String[] pid, String boottime) {
        Detector.Track t = new Detector.Track();
        for (int i = 0; i < times.length; i++) t.observe(times[i], svc[i], pid[i], boottime);
        return t;
    }

    private static void detector() {
        long start = 4_000L;                                   // START is 4 s (in ns)
        Armed hs = Armed.of(60_000L, START, "453", start + 20_000L, "453", 2, 0, true, false);
        ok("detector: the handshake alone is ARMED (precondition)", hs.armed());
        // t7: handshake ARMED, drawer ok, hd_server2 never started -> PENDING until START_MS, then NOT_ARMED
        Detector.Track none = new Detector.Track();
        none.observe(20_000L, "", "", "");
        ok("t7: no hd_server2 inside the start window: PENDING",
                Armed.withDetector(hs, start + Detector.START_MS, START, none).kind == ArmState.PENDING);
        ok("t7: no hd_server2 after the start window: NOT_ARMED",
                Armed.withDetector(hs, start + Detector.START_MS + 1, START, none).notArmed());
        ok("t7: the real t7 boot (vendor 9.51 s, 32(2) at 24.7 s, 33 -> 2, no hd_server2) blanks at 40 s",
                Armed.withDetector(Armed.of(40_000L, "9510983081", "1113", 24_728L, "1113", 2, 0, true, false), 40_000L,
                        "9510983081", none).notArmed());
        ok("detector: null track is not armed after the window", Armed.withDetector(hs, 400_000L, START, null).notArmed());
        // stock / t6: running with one pid for STABLE_MS -> ARMED
        Detector.Track steady = track(new long[] {20_000L, 30_000L, 32_000L}, new String[] {"running", "running", "running"},
                new String[] {"2949", "2949", "2949"}, "24858095826");
        ok("detector: same pid 12 s -> ARMED", Armed.withDetector(hs, 32_000L, START, steady).armed());
        ok("detector: same pid 11.999 s -> PENDING",
                Armed.withDetector(hs, 31_999L, START, steady).kind == ArmState.PENDING);
        ok("detector: ARMED names the pid", Armed.withDetector(hs, 32_000L, START, steady).why.contains("hd_server2 pid 2949"));
        // init restarts it every 5 s early in the boot: a new pid starts the clock again
        Detector.Track restarts = track(new long[] {20_000L, 25_000L, 30_000L, 35_000L, 40_000L},
                new String[] {"running", "restarting", "running", "restarting", "running"},
                new String[] {"1952", "", "1995", "", "2093"}, "24858095826");
        ok("detector: restart loop (pid changes every 5 s) -> PENDING in the window",
                Armed.withDetector(hs, 40_000L, START, restarts).kind == ArmState.PENDING);
        restarts.observe(start + Armed.WINDOW_MS + 1, "running", "9999", "24858095826");   // still restarting then
        ok("detector: restart loop past the window -> NOT_ARMED",
                Armed.withDetector(hs, start + Armed.WINDOW_MS + 1, START, restarts).notArmed());
        Detector.Track pidSwap = track(new long[] {20_000L, 40_000L}, new String[] {"running", "running"},
                new String[] {"2949", "3001"}, "24858095826");
        ok("detector: pid changed without a stop in between restarts the clock", pidSwap.stableFor(40_000L) == 0
                && Armed.withDetector(hs, 40_000L, START, pidSwap).kind == ArmState.PENDING);
        // later in the boot: the detector dies -> NOT_ARMED (blank), back to ARMED once a new pid is steady
        Detector.Track died = track(new long[] {20_000L, 300_000L}, new String[] {"running", "stopped"},
                new String[] {"2949", ""}, "24858095826");
        ok("detector: stopped after the window -> NOT_ARMED", Armed.withDetector(hs, 300_000L, START, died).notArmed());
        died.observe(310_000L, "running", "4000", "24858095826");
        ok("detector: restarted, 0 s -> NOT_ARMED after the window", Armed.withDetector(hs, 310_000L, START, died).notArmed());
        ok("detector: restarted, steady 12 s -> ARMED again", Armed.withDetector(hs, 322_000L, START, died).armed());
        // started once (ro.boottime set) but not running now, inside the window: PENDING (init restarts it)
        Detector.Track bootOnly = new Detector.Track();
        bootOnly.observe(20_000L, "restarting", "", "24858095826");
        ok("detector: started once, restarting now, in the window -> PENDING",
                Armed.withDetector(hs, 40_000L, START, bootOnly).kind == ArmState.PENDING && bootOnly.started);
        // a running service without a readable pid is no proof
        Detector.Track noPid = new Detector.Track();
        noPid.observe(20_000L, "running", "", "");
        noPid.observe(40_000L, "running", "", "");
        ok("detector: running without a pid is not running", noPid.stableFor(40_000L) < 0 && !noPid.started
                && Armed.withDetector(hs, start + Detector.START_MS + 1, START, noPid).notArmed());
        Detector.Track badPid = new Detector.Track();
        badPid.observe(20_000L, "running", "0", "");
        ok("detector: pid 0 is not a pid", badPid.stableFor(40_000L) < 0);
        // the handshake still rules: NOT_ARMED stays NOT_ARMED, PENDING stays PENDING with a steady detector
        Armed hsNot = Armed.of(60_000L, START, "453", start + 20_000L, "453", 1, 0, true, false);
        ok("detector: a steady detector does not lift a NOT_ARMED handshake",
                Armed.withDetector(hsNot, 32_000L, START, steady).notArmed());
        Armed hsPend = Armed.of(30_000L, START, "453", -1, "", -1, 0, false, false);
        ok("detector: a steady detector does not lift a PENDING handshake",
                Armed.withDetector(hsPend, 32_000L, START, steady).kind == ArmState.PENDING);
        ok("detector: no vendor start time -> NOT_ARMED", Armed.withDetector(hs, 32_000L, "", steady).notArmed());
        ok("detector: constants (12 s steady, 30 s first start)", Detector.STABLE_MS == 12_000L
                && Detector.START_MS == 30_000L && "hd_server2".equals(Detector.SERVICE));
        // Guard with the combined rule: t7 timeline (drawer ok, handshake ARMED, no detector) ends blanked
        Guard g = new Guard();
        NuiState okDrawer = NuiState.of("ok", "running", true);
        boolean blanked = false;
        for (long t = 26_000L; t <= 60_000L; t += 1_000L) {
            Armed a = Armed.withDetector(Armed.of(t, "9510983081", "1113", 24_728L, "1113", 2, 0, true, false), t,
                    "9510983081", none);
            Guard.Step st = g.tick(okDrawer, a, true, t);
            if (st.check && st.blank) blanked = true;
        }
        ok("t7 timeline through the Guard: the light goes off", blanked);
    }

    /**
     * RS30 beta1 live (2026-11-13, tester trial): the picture went dark for good with "the projector did not confirm
     * its start-up". The RS30 vendor never starts hd_server2: its xgimiconfig HumanDetect.ini has SOURCE_MODE 4 and
     * MULTTOFDETECT_START 1 (multi-point ToF threads inside xgimi_middle), and the stock v1.1.42 dump of that unit has
     * the switch on (Env HumanDetect_OnOff=1), nativeui running and no init.svc.hd_server2. The hd_server2 rule made
     * every RS30 boot NOT_ARMED 30 s after xgimi_middle. The detector service is model data (GmpfModel.detector).
     */
    private static void rs30Detector() {
        org.lumen.hal.GmpfModel x50 = org.lumen.hal.GmpfModel.of("g0111", "G0111", "");
        org.lumen.hal.GmpfModel x50max = org.lumen.hal.GmpfModel.of("g0100", "G0100", "");
        org.lumen.hal.GmpfModel rs30 = org.lumen.hal.GmpfModel.of("g0155", "G0155", "G0155");
        ok("model data: X50 Ultra and Ultra Max need hd_server2", "hd_server2".equals(Detector.serviceOf(x50))
                && "hd_server2".equals(Detector.serviceOf(x50max)));
        ok("model data: the RS30 has no detector service", rs30 != null && "".equals(Detector.serviceOf(rs30)));
        org.lumen.hal.GmpfModel titan = org.lumen.hal.GmpfModel.of("h0062", "H0062", "H0062");
        ok("model data: the TITAN Noir Pro needs hd_server2 (HumanDetect.ini of G0111)", titan != null
                && "hd_server2".equals(Detector.serviceOf(titan)));
        org.lumen.hal.GmpfModel titanNoir = org.lumen.hal.GmpfModel.of("h0061", "H0061", "H0061");
        ok("model data: the TITAN Noir needs hd_server2 (HumanDetect.ini of H0062)", titanNoir != null && titanNoir != titan
                && "hd_server2".equals(Detector.serviceOf(titanNoir)));
        org.lumen.hal.GmpfModel titanMax = org.lumen.hal.GmpfModel.of("h0063", "H0063", "H0063");
        ok("model data: the TITAN Noir Max needs hd_server2 (HumanDetect.ini of G0100)", titanMax != null
                && titanMax != titan && "hd_server2".equals(Detector.serviceOf(titanMax)));
        ok("model data: an unknown model needs hd_server2 (fail closed)", "hd_server2".equals(Detector.serviceOf(null)));
        ok("Track: the default and a null service look at hd_server2", "hd_server2".equals(new Detector.Track().service)
                && "hd_server2".equals(new Detector.Track(null).service) && !new Detector.Track().inVendor()
                && new Detector.Track("").inVendor() && new Detector.Track(" ").inVendor());

        String start = "4826195915";                             // stock RS30 dump: ro.boottime.xgimi_middle
        long d = 31_000L;                                        // 32(2) delivered
        Detector.Track inVendor = new Detector.Track(Detector.serviceOf(rs30));
        Armed at40 = Armed.withDetector(Armed.of(40_000L, start, "880", d, "880", 2, 0, true, false), 40_000L, start, inVendor);
        ok("RS30: handshake ARMED, no hd_server2 at 40 s -> ARMED (" + at40 + ")", at40.armed()
                && at40.why.contains(Detector.IN_VENDOR));
        Armed at400 = Armed.withDetector(Armed.of(400_000L, start, "880", d, "880", 2, 0, true, false), 400_000L, start,
                inVendor);
        ok("RS30: still ARMED long after the window", at400.armed());
        ok("RS30: a NOT_ARMED handshake stays NOT_ARMED (33 -> 1, pid changed, gave up, D late)",
                Armed.withDetector(Armed.of(40_000L, start, "880", d, "880", 1, 0, true, false), 40_000L, start, inVendor).notArmed()
                && Armed.withDetector(Armed.of(40_000L, start, "901", d, "880", 2, 0, true, false), 40_000L, start, inVendor).notArmed()
                && Armed.withDetector(Armed.of(40_000L, start, "880", -1, "", -1, 0, false, true), 40_000L, start, inVendor).notArmed()
                && Armed.withDetector(Armed.of(400_000L, start, "880", 300_000L, "880", 2, 0, true, false), 400_000L, start,
                        inVendor).notArmed());
        ok("RS30: a PENDING handshake stays PENDING", Armed.withDetector(Armed.of(20_000L, start, "880", -1, "", -1, 0,
                false, false), 20_000L, start, inVendor).kind == ArmState.PENDING);
        ok("RS30: the switch off is OFF, nothing to guard (stock RS30 MoreRepository: the same dialog, no detection)",
                Armed.withSwitch(at40, "", 0, 0, 40_000L, start).off());
        ok("RS30: switch on -> ARMED", Armed.withSwitch(at40, "", 1, 0, 40_000L, start).armed());

        // the whole boot through the Guard, as on the tester's unit: drawer ok, 62 on, no hd_server2 ever
        Guard g = new Guard();
        boolean blanked = false, told = false;
        for (long t = 6_000L; t <= 600_000L; t += 1_000L) {
            Armed hs = t < d ? Armed.of(t, start, "880", -1, "", -1, 0, false, false)
                    : Armed.of(t, start, "880", d, "880", 2, 0, true, false);
            Armed a = Armed.withSwitch(Armed.withDetector(hs, t, start, inVendor), "", t < 20_000L ? -1 : 1, 0, t, start);
            Guard.Step st = g.tick(OKS, a, t >= 45_000L, t);
            blanked |= st.blank || g.blanked();
            told |= st.notice != null;
            if (st.check) g.done(out(EnforceResult.ALREADY_SAFE), t);
        }
        ok("RS30 boot through the Guard: never blanked, no notice", !blanked && !told);

        // the X50 keeps the t7 rule through the model data: no hd_server2 = blank
        Detector.Track x50Track = new Detector.Track(Detector.serviceOf(x50));
        x50Track.observe(20_000L, "", "", "");
        ok("X50: handshake ARMED, no hd_server2 after the start window -> NOT_ARMED",
                Armed.withDetector(Armed.of(40_000L, START, "453", 24_000L, "453", 2, 0, true, false), 40_000L, START,
                        x50Track).notArmed());
        Detector.Track x50Max = new Detector.Track(Detector.serviceOf(x50max));
        ok("X50 Ultra Max: the same", Armed.withDetector(Armed.of(40_000L, START, "453", 24_000L, "453", 2, 0, true, false),
                40_000L, START, x50Max).notArmed());
        Detector.Track unknown = new Detector.Track(Detector.serviceOf(null));
        ok("unknown model: the same", Armed.withDetector(Armed.of(40_000L, START, "453", 24_000L, "453", 2, 0, true, false),
                40_000L, START, unknown).notArmed());
    }

    // ------------------------------------------------------------------ BlankCause (RS30 beta1 live: the BLANKED card
    // said "did not confirm its start-up" for every reason; it names the reason of the latest NOT_ARMED check now)
    private static void cause(String name, Armed a, BlankCause want) {
        ok("cause: " + name + " -> " + want + " (" + a + ", " + a.cause + ")", a.notArmed() && a.cause == want);
    }

    private static void blankCause() {
        long st = 4_000L;
        cause("no vendor start time", fin(60_000L, "", "453", st + 20_000L, "453", 2, false), BlankCause.NO_ANSWER);
        cause("garbage start time", fin(60_000L, "x", "453", st + 20_000L, "453", 2, false), BlankCause.NO_ANSWER);
        cause("zero start time", fin(60_000L, "0", "453", 20_000L, "453", 2, false), BlankCause.NO_ANSWER);
        cause("handshake gave up", fin(st + 1_000L, START, "453", -1, "", -1, true), BlankCause.NO_ANSWER);
        cause("D not sent, window passed", fin(st + Armed.WINDOW_MS + 1, START, "453", -1, "", -1, false), BlankCause.LATE);
        cause("D after the window", fin(400_000L, START, "453", st + Armed.WINDOW_MS + 1, "453", 2, false), BlankCause.LATE);
        cause("vendor restarted (pid)", fin(60_000L, START, "999", st + 20_000L, "453", 2, false), BlankCause.RESTARTED);
        cause("no pid now", fin(60_000L, START, "", st + 20_000L, "453", 2, false), BlankCause.RESTARTED);
        cause("33 read 1", fin(60_000L, START, "453", st + 20_000L, "453", 1, false), BlankCause.NOT_CONFIRMED);
        cause("33 unreadable past the budget", fin(60_000L, START, "453", st + 20_000L, "453", -1, false), BlankCause.NO_ANSWER);
        cause("33 no real value when the window passed", Armed.of(st + Armed.WINDOW_MS + 1, START, "453", st + 34_000L,
                "453", -1, 1, false, false), BlankCause.NO_ANSWER);
        Detector.Track never = new Detector.Track();
        never.observe(40_000L, "", "", "");
        cause("hd_server2 never started", Armed.withDetector(fin(40_000L, START, "453", 24_000L, "453", 2, false), 40_000L,
                START, never), BlankCause.DETECTOR_MISSING);
        cause("detector check without a start time", Armed.withDetector(fin(40_000L, START, "453", 24_000L,
                "453", 2, false), 40_000L, "", never),
                BlankCause.NO_ANSWER);
        Detector.Track flap = new Detector.Track();
        flap.observe(399_000L, "running", "812", "9000000000");
        cause("hd_server2 not steady after the window", Armed.withDetector(fin(400_000L, START, "453", 24_000L, "453", 2,
                false), 400_000L, START, flap), BlankCause.DETECTOR_UNSTEADY);
        Armed on = fin(60_000L, START, "453", 24_000L, "453", 2, false);
        ok("switch off: OFF carries no blank reason", Armed.withSwitch(on, "", 0, 0, 60_000L, START).cause == BlankCause.NONE);
        cause("62 unreadable", Armed.withSwitch(on, "", -1, Handshake.READ_TRIES, 60_000L, START), BlankCause.NO_ANSWER);
        cause("62 not read when the window passed", Armed.withSwitch(on, "", -1, 0, 400_000L, START), BlankCause.NO_ANSWER);
        cause("62 check without a start time", Armed.withSwitch(on, "", -1, 0, 60_000L, ""), BlankCause.NO_ANSWER);
        cause("a NOT_ARMED handshake keeps its reason through the detector and the switch",
                Armed.withSwitch(Armed.withDetector(fin(60_000L, START, "999", 24_000L, "453", 2, false), 60_000L, START,
                        never), "", 1, 0, 60_000L, START), BlankCause.RESTARTED);
        ok("cause: ARMED and PENDING carry none", on.armed() && on.cause == BlankCause.NONE
                && fin(st + 100_000L, START, "453", -1, "", -1, false).cause == BlankCause.NONE);
        ok("cause: off only with the switch off", Armed.withSwitch(on, "", 0, 0, 60_000L, START).off()
                && !fin(60_000L, START, "453", st + 20_000L, "453", 1, false).off()
                && !Armed.withSwitch(on, "", -1, Handshake.READ_TRIES, 60_000L, START).off()
                && !Armed.withSwitch(on, "", 1, 0, 60_000L, START).off());

        // through the Guard: the BLANKED notice names the reason of the latest NOT_ARMED tick, other notices none
        Armed late = fin(st + Armed.WINDOW_MS + 1, START, "453", -1, "", -1, false);
        Guard g = new Guard();
        Guard.Step x = g.tick(OKS, late, true, 300_000L);
        ok("guard cause: a blank check", x.check && x.blank && x.cause == BlankCause.NONE);
        g.done(out(EnforceResult.SWITCHED), 300_100L);
        Guard.Step told = noticeStep(g, late, 301_000L, 330_000L);
        ok("guard cause: BLANKED names LATE", told != null && told.notice == GuardNotice.BLANKED && told.cause == BlankCause.LATE);

        Armed restarted = fin(60_000L, START, "999", st + 20_000L, "453", 2, false);
        Armed pend = fin(st + 100_000L, START, "453", -1, "", -1, false);
        g = new Guard();
        g.tick(OKS, late, true, 0L);
        g.done(out(EnforceResult.SWITCHED), 100L);
        g.tick(OKS, restarted, true, 1_000L);
        told = noticeStep(g, pend, 2_000L, 30_000L);
        ok("guard cause: the notice names the latest NOT_ARMED reason, a PENDING tick keeps it", told != null
                && told.notice == GuardNotice.BLANKED && told.cause == BlankCause.RESTARTED);

        g = new Guard();
        Armed off = Armed.withSwitch(on, "", 0, 0, 60_000L, START);
        Guard.Step first = g.tick(OKS, off, true, 0L);
        told = noticeStep(g, off, 1_000L, 30_000L);
        ok("guard: switch off = no check, no blank, no notice", !first.check && !g.blanked() && told == null);
        ok("guard cause: Step.NONE has none", Guard.Step.NONE.cause == BlankCause.NONE);
    }

    // ------------------------------------------------------------------ one detector restart vs a loop (a user report:
    // one hd_server2 exit after a memory stall showed "keeps stopping ... Restart the projector" although the picture
    // came back by itself 12 s later)
    private static final String BT = "24858095826";

    /** hd_server2 observed every second from t0 to t1 (exclusive) running with pid */
    private static void run(Detector.Track d, long t0, long t1, String pid) {
        for (long t = t0; t < t1; t += 1000) d.observe(t, "running", pid, BT);
    }

    private static void noted(List<String> notes, Guard.Step y, long t) {
        if (y.notice != null) notes.add(y.notice + ":" + y.cause + "@" + t / 1000);
    }

    private static Armed det(Detector.Track d, long now) {
        return Armed.withDetector(fin(now, START, "453", 24_000L, "453", 2, false), now, START, d);
    }

    private static void detectorRestart() {
        ok("restart rule: 3 stops in 10 min, back within START_MS + STABLE_MS (42 s)", Detector.REPEAT_STOPS == 3
                && Detector.REPEAT_WINDOW_MS == 600_000L && Detector.BACK_MS == 42_000L);
        // a user report: pid 3059 steady from the boot for hours, exits at 14360.93 s, init's new pid 26132 by the next look
        Detector.Track d = new Detector.Track();
        run(d, 20_000L, 60_000L, "3059");
        d.observe(14_360_000L, "running", "3059", BT);
        d.observe(14_361_000L, "running", "26132", BT);
        Armed a = det(d, 14_362_000L);
        cause("LR-U06VHG: one restart, 2 s old", a, BlankCause.DETECTOR_RESTARTED);
        ok("LR-U06VHG: the log names the stop count (" + a.why + ")", a.why.contains("1 stop(s) in 10 min")
                && a.why.contains("restarting"));
        Guard g = new Guard();
        Guard.Step st = g.tick(OKS, a, true, 14_362_000L);
        ok("LR-U06VHG: the picture is covered at once (fail closed)", st.check && st.blank);
        g.done(out(EnforceResult.SWITCHED), 14_362_100L);
        List<String> notes = new ArrayList<>();
        Guard.Step back = null;
        for (long t = 14_362_000L; t < 14_400_000L && back == null; t += 1000) {
            d.observe(t, "running", "26132", BT);
            Guard.Step y = g.tick(OKS, det(d, t), true, t);
            noted(notes, y, t);
            if (y.check && y.restore) back = g.done(out(EnforceResult.SWITCHED), t + 100);
            else if (y.check) noted(notes, g.done(out(EnforceResult.ALREADY_SAFE), t + 100), t);
        }
        ok("LR-U06VHG: one card, the calm one (" + notes + ")", notes.size() == 1
                && notes.get(0).startsWith("BLANKED:DETECTOR_RESTARTED@"));
        ok("LR-U06VHG: the picture comes back by itself 12 s after the new pid", back != null && back.dismiss
                && !g.blanked());

        // a second stop in the same incident is still one restart; the third within 10 min is a loop
        d = new Detector.Track();
        run(d, 20_000L, 60_000L, "100");
        d.observe(400_000L, "restarting", "", BT);
        cause("one stop, not running yet", det(d, 401_000L), BlankCause.DETECTOR_RESTARTED);
        run(d, 405_000L, 410_000L, "101");
        d.observe(410_000L, "restarting", "", BT);
        cause("two stops in 10 min, 1 s ago", det(d, 411_000L), BlankCause.DETECTOR_RESTARTED);
        run(d, 415_000L, 500_000L, "102");
        ok("back and steady: ARMED", det(d, 499_000L).armed());
        d.observe(500_000L, "running", "103", BT);
        cause("third stop in 10 min: keeps stopping", det(d, 501_000L), BlankCause.DETECTOR_UNSTEADY);
        ok("the loop log line has no restarting note", !det(d, 501_000L).why.contains("restarting")
                && det(d, 501_000L).why.contains("3 stop(s)"));
        // the loop ended long ago (more than 10 min): the next single restart is one restart again (a 4th stop is kept)
        run(d, 501_000L, 1_200_000L, "103");
        d.observe(1_200_000L, "running", "104", BT);
        cause("one restart 11.7 min after a loop", det(d, 1_201_000L), BlankCause.DETECTOR_RESTARTED);
        // the same three stops spread over more than 10 min: never more than two in the window
        d = new Detector.Track();
        run(d, 20_000L, 60_000L, "200");
        d.observe(400_000L, "running", "201", BT);
        run(d, 401_000L, 760_000L, "201");
        d.observe(760_000L, "running", "202", BT);
        run(d, 761_000L, 1_010_000L, "202");
        d.observe(1_010_000L, "running", "203", BT);
        cause("three stops in 10.2 min: one restart now", det(d, 1_011_000L), BlankCause.DETECTOR_RESTARTED);
        ok("stops counted in the window: 2", d.stopsSince(1_011_000L - Detector.REPEAT_WINDOW_MS) == 2);

        // stopped and not back: the promise holds for BACK_MS after the stop, then the card asks for a restart
        d = new Detector.Track();
        run(d, 20_000L, 60_000L, "300");
        for (long t = 400_000L; t <= 400_000L + Detector.BACK_MS + 1; t += 1000) d.observe(t, "restarting", "", BT);
        cause("not back after BACK_MS", det(d, 400_000L + Detector.BACK_MS + 1), BlankCause.DETECTOR_UNSTEADY);
        cause("still inside BACK_MS", det(d, 400_000L + Detector.BACK_MS), BlankCause.DETECTOR_RESTARTED);

        // early exits in the boot (never steady yet) are no stops: the first restart after it is a single one
        d = track(new long[] {20_000L, 25_000L, 30_000L, 35_000L, 40_000L},
                new String[] {"running", "restarting", "running", "restarting", "running"},
                new String[] {"1952", "", "1995", "", "2093"}, BT);
        ok("boot loop before the first steady run: no stop counted", d.stopsSince(0) == 0 && !d.steadySeen);
        run(d, 41_000L, 300_000L, "2093");
        d.observe(300_000L, "running", "2200", BT);
        cause("first restart after the boot loop", det(d, 301_000L), BlankCause.DETECTOR_RESTARTED);
        // never steady at all when the window passed: no restart to promise
        Detector.Track flap = new Detector.Track();
        flap.observe(399_000L, "running", "812", BT);
        cause("never steady: keeps stopping", det(flap, 400_000L), BlankCause.DETECTOR_UNSTEADY);

        // switched on again after the boot: stops before that moment do not count, a stop before it promises nothing
        d = new Detector.Track();
        run(d, 20_000L, 60_000L, "400");
        d.observe(100_000L, "running", "401", BT);
        run(d, 101_000L, 120_000L, "401");
        d.observe(120_000L, "stopped", "", BT);                           // the switch turned off: the vendor stops it
        ok("stops before the switch-on are not counted", d.stopsSince(200_000L) == 0 && d.stopsSince(0) == 2);
        ok("a stop before from: not back", d.notSteady(130_000L, 125_000L) == BlankCause.DETECTOR_UNSTEADY);
        run(d, 210_000L, 260_000L, "402");
        d.observe(260_000L, "running", "403", BT);
        ok("a stop after the switch-on: one restart", d.notSteady(261_000L, 200_000L) == BlankCause.DETECTOR_RESTARTED);

        // the Guard: the calm card is told again when the reason changes in the same blank, never the other way round
        d = new Detector.Track();
        run(d, 20_000L, 60_000L, "500");
        d.observe(400_000L, "running", "501", BT);
        g = new Guard();
        g.tick(OKS, det(d, 400_000L), true, 400_000L);
        g.done(out(EnforceResult.SWITCHED), 400_100L);
        notes.clear();
        String[] pids = {"501", "502", "503"};
        for (long t = 401_000L; t < 460_000L; t += 1000) {
            String p = pids[t < 406_000L ? 0 : t < 411_000L ? 1 : 2];                // stops at 406 s and 411 s
            d.observe(t, "running", p, BT);
            Guard.Step y = g.tick(OKS, det(d, t), true, t);
            noted(notes, y, t);
            if (y.check && y.restore) break;
            if (y.check) noted(notes, g.done(out(EnforceResult.ALREADY_SAFE), t + 100), t);
        }
        ok("guard: calm card, then once it keeps stopping the restart card (" + notes + ")", notes.size() == 2
                && notes.get(0).startsWith("BLANKED:DETECTOR_RESTARTED@") && notes.get(1).startsWith("BLANKED:DETECTOR_UNSTEADY@411"));
        ok("guard: still covered while it settles", g.blanked());
        // the other way round (keeps stopping told, later a single restart): no calmer card in the same blank
        g = new Guard();
        Detector.Track loop = new Detector.Track();
        run(loop, 20_000L, 60_000L, "600");
        long[] at = {400_000L, 410_000L, 420_000L};
        for (int i = 0; i < at.length; i++) loop.observe(at[i], "running", "60" + (i + 1), BT);
        g.tick(OKS, det(loop, 420_000L), true, 420_000L);
        g.done(out(EnforceResult.SWITCHED), 420_100L);
        Guard.Step first = noticeStep(g, det(loop, 421_000L), 421_000L, 450_000L);
        ok("guard: the restart card for a loop", first != null && first.cause == BlankCause.DETECTOR_UNSTEADY);
        Detector.Track calm = new Detector.Track();
        run(calm, 20_000L, 60_000L, "700");
        calm.observe(450_000L, "running", "701", BT);
        ok("guard: no calmer card in the same blank", noticeStep(g, det(calm, 451_000L), 451_000L, 470_000L) == null);
    }

    /** ticks g with d every second from t0 (a check is done at once) until a notice comes; null when none before t1 */
    private static Guard.Step noticeStep(Guard g, Armed d, long t0, long t1) {
        for (long t = t0; t < t1; t += 1_000L) {
            Guard.Step y = g.tick(OKS, d, true, t);
            if (y.notice != null) return y;
            if (y.check) {
                Guard.Step z = g.done(out(EnforceResult.ALREADY_SAFE), t + 100);
                if (z.notice != null) return z;
            }
        }
        return null;
    }

    private static void armed() {
        long st = 4_000L;
        ok("armed: D 20 s after start, same pid, 33 = 2",
                fin(60_000L, START, "453", st + 20_000L, "453", 2, false).kind == ArmState.ARMED);
        ok("armed: at the window edge", fin(400_000L, START, "453", st + Armed.WINDOW_MS, "453", 2, false).kind
                == ArmState.ARMED);
        ok("not armed: D 1 ms after the window",
                fin(400_000L, START, "453", st + Armed.WINDOW_MS + 1, "453", 2, false).notArmed());
        ok("pending: D not sent, inside the window", fin(st + 100_000L, START, "453", -1, "", -1, false).kind
                == ArmState.PENDING);
        ok("not armed: D not sent, window passed", fin(st + Armed.WINDOW_MS + 1, START, "453", -1, "", -1, false)
                .notArmed());
        ok("not armed: handshake gave up", fin(st + 1_000L, START, "453", -1, "", -1, true).notArmed());
        ok("not armed: vendor restarted (pid)", fin(60_000L, START, "999", st + 20_000L, "453", 2, false).notArmed());
        ok("not armed: no pid now", fin(60_000L, START, "", st + 20_000L, "453", 2, false).notArmed());
        ok("not armed: 33 read 1", fin(60_000L, START, "453", st + 20_000L, "453", 1, false).notArmed());
        ok("not armed: 33 unreadable past the budget", fin(60_000L, START, "453", st + 20_000L, "453", -1, false).notArmed());
        ok("not armed: no vendor start time", fin(60_000L, "", "453", st + 20_000L, "453", 2, false).notArmed());
        ok("not armed: garbage start time", fin(60_000L, "x", "453", st + 20_000L, "453", 2, false).notArmed());
        ok("not armed: zero start time", fin(60_000L, "0", "453", 20_000L, "453", 2, false).notArmed());

        // 33 without a real value after D: PENDING while the read is retried, NOT_ARMED once the budget is spent
        long d = st + 34_000L;
        ok("pending: D delivered, 33 not read yet", Armed.of(d + 600L, START, "453", d, "453", -1, 0, false, false).kind
                == ArmState.PENDING);
        ok("pending: one unreadable read after D", Armed.of(d + 600L, START, "453", d, "453", -1, 1, false, false).kind
                == ArmState.PENDING);
        ok("pending: four unreadable reads", Armed.of(d + 12_000L, START, "453", d, "453", -1,
                Handshake.READ_TRIES - 1, false, false).kind == ArmState.PENDING);
        ok("not armed: unreadable READ_TRIES times", Armed.of(d + 12_000L, START, "453", d, "453", -1,
                Handshake.READ_TRIES, false, false).notArmed());
        ok("not armed: unreadable past the budget, a real 2 seen before", Armed.of(d + 600_000L, START, "453", d, "453",
                -1, Handshake.READ_TRIES + 3, true, false).notArmed());
        ok("not armed: no real value when the window passed", Armed.of(st + Armed.WINDOW_MS + 1, START, "453", d, "453",
                -1, 1, false, false).notArmed());
        ok("pending: a recheck after the window unreadable once, 2 seen before", Armed.of(d + 600_000L, START, "453", d,
                "453", -1, 1, true, false).kind == ArmState.PENDING);
        ok("not armed: unreadable but the pid changed", Armed.of(d + 600L, START, "454", d, "453", -1, 1, false, false)
                .notArmed());
        ok("not armed: unreadable but the handshake gave up before D", Armed.of(d + 600L, START, "453", -1, "", -1, 1,
                false, true).notArmed());
        ok("not armed: real 1 after D", Armed.of(d + 600L, START, "453", d, "453", 1, 0, true, false).notArmed());
        ok("not armed: real 0 after D", Armed.of(d + 600L, START, "453", d, "453", 0, 0, true, false).notArmed());
        ok("armed: real 2 after an unreadable one", Armed.of(d + 3_600L, START, "453", d, "453", 2, 0, true, false).kind
                == ArmState.ARMED);
        // the t6 boot (dsu_t6_20261108): D at 48.213 s, the first tick 0.6 s later had no read yet
        String t6 = "14552000000";   // xgimi_middle 14.552 s (D 34 s after it)
        ok("t6 boot: tick between D and the first read is PENDING, not NOT_ARMED", Armed.of(48_791L, t6, "1113",
                48_213L, "1113", -1, 0, false, false).kind == ArmState.PENDING);
        ok("t6 boot: then 33 -> 2 is ARMED", Armed.of(49_794L, t6, "1113", 48_213L, "1113", 2, 0, true, false).kind
                == ArmState.ARMED);
        Handshake.Status s = new Handshake.Status();
        s.stoppedAt = d;
        s.pidAtStop = "453";
        s.unreadable = 2;
        ok("Status overload: unreadable counts", Armed.of(d + 600L, START, "453", s).kind == ArmState.PENDING);
        s.unreadable = Handshake.READ_TRIES;
        ok("Status overload: budget spent", Armed.of(d + 600L, START, "453", s).notArmed());
        s.state = 2;
        s.unreadable = 0;
        s.seen = true;
        ok("Status overload: 2", Armed.of(d + 600L, START, "453", s).kind == ArmState.ARMED);

        // the user's eye-protection switch (read only): 62 and persist.sys.humandetect.enable
        Armed ok2 = fin(60_000L, START, "453", st + 20_000L, "453", 2, false);
        Armed bad = fin(60_000L, START, "453", st + 20_000L, "453", 1, false);
        Armed pend = fin(st + 100_000L, START, "453", -1, "", -1, false);
        ok("switch on, no property (DSU / Lumen /data): ARMED", Armed.withSwitch(ok2, "", 1, 0, 60_000L, START).armed());
        ok("switch on, property true: ARMED", Armed.withSwitch(ok2, "true", 1, 0, 60_000L, START).armed());
        // t13 live #2: the property lives in each system's own /data; a stale false must never blank when 62 reads on
        Armed x = Armed.withSwitch(ok2, "false", 1, 0, 60_000L, START);
        ok("stale property false with 62 on: still ARMED (62 decides)", x.armed() && !x.off());
        ok("stale property is named in the log line", x.why.contains("persist.sys.humandetect.enable=false"));
        ok("stale property 0 / junk with 62 on: ARMED", Armed.withSwitch(ok2, "0", 1, 0, 60_000L, START).armed()
                && Armed.withSwitch(ok2, "x", 1, 0, 60_000L, START).armed());
        ok("property false, 62 not read yet: PENDING (not OFF)", Armed.withSwitch(ok2, "false", -1, 0, 60_000L, START)
                .kind == ArmState.PENDING);
        x = Armed.withSwitch(ok2, "false", -1, 1, st + Armed.WINDOW_MS + 1, START);
        ok("property false, 62 never read after the window: NOT_ARMED, not OFF (fail closed)", x.notArmed() && !x.off());
        ok("property false keeps another NOT_ARMED as it is", Armed.withSwitch(bad, "false", 1, 0, 60_000L, START)
                .equals(bad));
        x = Armed.withSwitch(ok2, "", 0, 0, 60_000L, START);
        ok("62 off: OFF (stock: no detection, the picture stays on)", x.off() && !x.notArmed() && !x.armed()
                && x.kind == ArmState.OFF);
        x = Armed.withSwitch(ok2, "true", 0, 0, 60_000L, START);
        ok("62 off wins over a property true", x.off());
        x = Armed.withSwitch(bad, "", 0, 0, 60_000L, START);
        ok("62 off wins over another NOT_ARMED reason (nothing to guard)", x.off());
        ok("62 off wins over PENDING", Armed.withSwitch(pend, "", 0, 0, st + 100_000L, START).off());
        x = Armed.withSwitch(bad, "", 1, 0, 60_000L, START);
        ok("switch on keeps another NOT_ARMED", x.notArmed() && !x.off());
        ok("switch on keeps PENDING", Armed.withSwitch(pend, "", 1, 0, st + 100_000L, START).kind == ArmState.PENDING);
        ok("62 not read yet, inside the window: PENDING", Armed.withSwitch(ok2, "", -1, 0, 60_000L, START).kind
                == ArmState.PENDING);
        x = Armed.withSwitch(ok2, "", -1, Handshake.READ_TRIES, 60_000L, START);
        ok("62 unreadable READ_TRIES times: NOT_ARMED (not OFF, fail closed)", x.notArmed() && !x.off());
        ok("62 never read when the window passed: NOT_ARMED", Armed.withSwitch(ok2, "", -1, 1,
                st + Armed.WINDOW_MS + 1, START).notArmed());
        ok("62 not read, no vendor start: NOT_ARMED", Armed.withSwitch(ok2, "", -1, 0, 60_000L, "").notArmed());
        ok("OFF part of equals", !Armed.withSwitch(ok2, "", 0, 0, 60_000L, START).equals(
                Armed.withSwitch(ok2, "x", 1, 0, 60_000L, START)));
        ok("OFF named in the log line", Armed.withSwitch(ok2, "", 0, 0, 60_000L, START).why.contains("switched off"));

        // the off to on edge of the switch (the vendor starts hd_server2 from then)
        StockSwitch.Edge e = new StockSwitch.Edge();
        e.observe(1, 10_000L);
        ok("edge: a first value of on is no edge", e.onAt == -1);
        e.observe(0, 20_000L);
        ok("edge: off is no edge", e.onAt == -1);
        e.observe(-1, 21_000L);
        e.observe(1, 22_000L);
        ok("edge: off, unreadable, on = an edge at the on", e.onAt == 22_000L);
        e.observe(1, 23_000L);
        ok("edge: on again keeps the time", e.onAt == 22_000L);
        e.observe(0, 30_000L);
        ok("edge: off keeps the last edge", e.onAt == 22_000L);
        e.observe(1, 40_000L);
        ok("edge: the next off to on moves it", e.onAt == 40_000L);
        StockSwitch.Edge e2 = new StockSwitch.Edge();
        e2.observe(-1, 1_000L);
        e2.observe(1, 2_000L);
        ok("edge: unreadable then on is no edge", e2.onAt == -1);
        liveStaleProp();

        // the switch reader: 62 every RECHECK_MS, every FAST_MS for FAST_FOR_MS after a poke
        ok("reader: normal period RECHECK_MS", StockSwitch.nextDelay(100_000L, -1) == Handshake.RECHECK_MS);
        ok("reader: fast after a poke", StockSwitch.nextDelay(100_000L, 100_000L + StockSwitch.FAST_FOR_MS) == StockSwitch.FAST_MS);
        ok("reader: back to normal after the fast window", StockSwitch.nextDelay(200_000L, 150_000L) == Handshake.RECHECK_MS);
        ok("reader: fast period a few seconds", StockSwitch.FAST_MS > 0 && StockSwitch.FAST_MS <= 3_000L
                && StockSwitch.FAST_FOR_MS >= 20_000L);
        ok("prop change pokes", StockSwitch.propChanged("false", "true") && StockSwitch.propChanged("", "false")
                && StockSwitch.propChanged("true", ""));
        ok("prop unchanged / first look: no poke", !StockSwitch.propChanged("true", "true") && !StockSwitch.propChanged(null, "false"));

        // StockSwitch.read: retries like 33, never more than READ_TRIES in a row
        StockSwitch.Status sw = new StockSwitch.Status();
        final int[] n = {0};
        final List<Long> slept = new ArrayList<>();
        StockSwitch.Env env = new StockSwitch.Env() {
            @Override public void sleep(long ms) { slept.add(ms); }

            @Override public void log(String msg) { }
        };
        StockSwitch.read(() -> { n[0]++; if (n[0] < 3) throw new IllegalStateException("x"); return true; }, sw, env);
        ok("switch read: two failures then on", sw.value == 1 && sw.unreadable == 0 && n[0] == 3
                && slept.equals(List.of(Handshake.READ_RETRY_MS, Handshake.READ_RETRY_MS)));
        n[0] = 0;
        StockSwitch.read(() -> { n[0]++; throw new IllegalStateException("x"); }, sw, env);
        ok("switch read: budget spent", sw.value == -1 && sw.unreadable == Handshake.READ_TRIES && n[0] == Handshake.READ_TRIES);
        n[0] = 0;
        StockSwitch.read(() -> { n[0]++; throw new IllegalStateException("x"); }, sw, env);
        ok("switch read: after the budget one read per call", n[0] == 1 && sw.unreadable == Handshake.READ_TRIES + 1);
        StockSwitch.read(() -> false, sw, env);
        ok("switch read: off", sw.value == 0 && sw.unreadable == 0);
    }

    /** A finished read: -1 = unreadable after all retries. */
    /**
     * t13 live #2 (2026-11-08 22:1x): protection switched on again in the stock system (62 on, hd_server2 running),
     * then the same DSU trial booted; its own /data still held persist.sys.humandetect.enable=false from the earlier
     * menu write and the old rule covered the picture for good. The whole chain as Watch builds it: handshake armed,
     * hd_server2 running steadily, 62 on, property false = ARMED, and the Guard never blanks.
     */
    private static void liveStaleProp() {
        long st = 4_000L;                       // xgimi_middle at 4 s (START)
        long d = st + 34_000L;                  // 32(2) delivered
        Detector.Track det = new Detector.Track();
        det.observe(st + 10_000L, "running", "2772", "14000000000");
        long now = st + 400_000L;               // long after the boot window, as live
        det.observe(now, "running", "2772", "14000000000");
        Armed hs = Armed.of(now, START, "726", d, "726", 2, 0, true, false);
        Armed chain = Armed.withSwitch(Armed.withDetector(hs, now, START, det), "false", 1, 0, now, START);
        ok("live: handshake + steady hd_server2 + 62 on + stale prop false = ARMED (" + chain + ")", chain.armed());
        Guard g = new Guard();
        boolean blanked = false;
        for (long t = now; t < now + 300_000L; t += 1000) {
            det.observe(t, "running", "2772", "14000000000");
            Armed a = Armed.withSwitch(Armed.withDetector(Armed.of(t, START, "726", d, "726", 2, 0, true, false), t, START,
                    det), "false", 1, 0, t, START);
            Guard.Step s = g.tick(OKS, a, true, t);
            blanked |= s.blank || g.blanked();
            if (s.check) g.done(out(EnforceResult.ALREADY_SAFE), t);
        }
        ok("live: 5 min with the stale prop false: never blanked", !blanked);

        // the same with 62 off: OFF (62 is the truth both ways)
        Armed off = Armed.withSwitch(Armed.withDetector(hs, now, START, det), "true", 0, 0, now, START);
        ok("live: prop true but 62 off = OFF", off.off());
        switchOffLikeStock(st, d, now);
    }

    /**
     * a tester's X50 beta6 / beta7 (2026-11-15): eye protection turned off from the quick menu or the full menu brought up
     * a full-screen card "Eye protection / Off. The picture stays dark while it is off." that stayed behind every
     * menu until "Turn on" was pressed. Stock X50 (newsettings MoreRepository.setHumanDetectOnOff, sha a0e77bcc):
     * Turn off / Cancel dialog with the warning, then 61(false), no detection and the picture stays on. The whole
     * chain as Watch builds it (StockSwitch.Edge, Armed, Guard) must never cover the picture while 62 reads off.
     */
    private static void switchOffLikeStock(long st, long d, long now) {
        Detector.Track det = new Detector.Track();
        det.observe(st + 10_000L, "running", "2772", "14000000000");
        StockSwitch.Edge edge = new StockSwitch.Edge();
        Guard g = new Guard();
        boolean blanked = false;
        String notes = "";
        long t = now;
        // armed and on, then turned off at now + 10 s: hd_server2 stops (the vendor runs no detection)
        for (; t < now + 310_000L; t += 1000) {
            boolean on = t < now + 10_000L;
            det.observe(t, on ? "running" : "stopped", on ? "2772" : "", "14000000000");
            edge.observe(on ? 1 : 0, t);
            Armed a = Armed.withSwitch(Armed.withDetector(Armed.of(t, START, "726", d, "726", 2, 0, true, false), t, START,
                    edge.onAt, det), "", on ? 1 : 0, 0, t, START);
            NuiState drawer = on ? OKS : NuiState.of("ok", "stopped", true);
            Guard.Step s = g.tick(drawer, a, true, t);
            blanked |= s.blank || g.blanked() || g.coverWanted();
            if (s.notice != null) notes += s.notice + ",";
            if (s.check) g.done(out(EnforceResult.EYE_FOLLOW), t);
        }
        ok("stock off: 5 min off, the drawer stopped too: never covered, nothing told (" + notes + ")", !blanked
                && notes.isEmpty());

        // turned on again: the vendor starts hd_server2 3 s later, steady 12 s after that: the picture stays on
        long onAt = t;
        for (; t < onAt + 120_000L; t += 1000) {
            boolean up = t >= onAt + 3_000L;
            det.observe(t, up ? "running" : "stopped", up ? "9001" : "", "14000000000");
            edge.observe(1, t);
            Armed a = Armed.withSwitch(Armed.withDetector(Armed.of(t, START, "726", d, "726", 2, 0, true, false), t, START,
                    edge.onAt, det), "", 1, 0, t, START);
            Guard.Step s = g.tick(OKS, a, true, t);
            blanked |= s.blank || g.blanked();
            if (s.check) g.done(out(EnforceResult.ALREADY_SAFE), t);
            if (t == onAt + 3_000L + Detector.STABLE_MS + 1_000L) ok("stock on again: ARMED once hd_server2 runs steadily ("
                    + a + ")", a.armed());
        }
        ok("stock on again: the picture stays on while the vendor starts its detector", !blanked && edge.onAt == onAt);

        // turned on again, but the detector never comes back: PENDING for its start window, then covered (fail closed)
        Detector.Track dead = new Detector.Track();
        dead.observe(st + 10_000L, "running", "2772", "14000000000");
        long on2 = now + 1_000_000L;
        long bAt = -1;
        g = new Guard();
        notes = "";
        for (t = on2; t < on2 + 120_000L; t += 1000) {
            dead.observe(t, "stopped", "", "14000000000");
            Armed a = Armed.withSwitch(Armed.withDetector(Armed.of(t, START, "726", d, "726", 2, 0, true, false), t, START,
                    on2, dead), "", 1, 0, t, START);
            Guard.Step s = g.tick(OKS, a, true, t);
            if (s.blank && bAt < 0) bAt = t;
            if (s.notice != null) notes += s.notice + ",";
            if (s.check) {
                Guard.Step dn = g.done(out(EnforceResult.SWITCHED), t);
                if (dn.notice != null) notes += dn.notice + ",";
            }
        }
        ok("on again, detector dead: covered only after START_MS + STABLE_MS (" + (bAt - on2) + " ms)",
                bAt - on2 > Detector.START_MS + Detector.STABLE_MS && bAt - on2 <= Detector.START_MS + Detector.STABLE_MS + 2_000L);
        ok("on again, detector dead: BLANKED told once (" + notes + ")", notes.equals("BLANKED,"));
        // the user turns it off again over that cover (gear -> menu): the cover goes, the card is closed
        boolean dismissed = false;
        for (long u = t; u < t + 10_000L && !dismissed; u += 1000) {
            Armed a = Armed.withSwitch(Armed.withDetector(Armed.of(u, START, "726", d, "726", 2, 0, true, false), u, START,
                    on2, dead), "", 0, 0, u, START);
            Guard.Step s = g.tick(OKS, a, true, u);
            ok("off over the cover: no blank check", !s.blank);
            if (s.check && s.restore) dismissed = g.done(new Enforce.Outcome(EnforceResult.SWITCHED, "test"), u).dismiss;
        }
        ok("off over the cover: the cover goes and the card is closed", dismissed && !g.blanked() && !g.coverWanted());

        // never started since the boot (protection off at boot), turned on 10 min later: PENDING 30 s, not NOT_ARMED
        Detector.Track none = new Detector.Track();
        none.observe(now, "", "", "");
        long on3 = now + 600_000L;
        Armed h = Armed.of(on3 + 1_000L, START, "726", d, "726", 2, 0, true, false);
        ok("off since the boot, just turned on: PENDING", Armed.withDetector(h, on3 + 1_000L, START, on3, none).kind
                == ArmState.PENDING);
        ok("off since the boot, turned on, no start in START_MS: NOT_ARMED (never started)",
                Armed.withDetector(h, on3 + Detector.START_MS + 1, START, on3, none).cause == BlankCause.DETECTOR_MISSING
                && Armed.withDetector(h, on3 + Detector.START_MS + 1, START, on3, none).why.contains("turned on"));
        ok("without an edge the boot window applies (unchanged)", Armed.withDetector(h, on3 + 1_000L, START, -1L, none)
                .cause == BlankCause.DETECTOR_MISSING
                && Armed.withDetector(h, on3 + 1_000L, START, none).equals(Armed.withDetector(h, on3 + 1_000L, START, -1L, none)));
        ok("an edge before the vendor start is no edge", Armed.withDetector(h, on3 + 1_000L, START, 1_000L, none)
                .cause == BlankCause.DETECTOR_MISSING);
        ok("an edge before the vendor start keeps the boot window (PENDING 29 s after an edge 3 s before the start)",
                Armed.withDetector(h, 33_000L, START, 1_000L, none).kind == ArmState.PENDING
                && Armed.withDetector(h, 35_000L, START, 1_000L, none).cause == BlankCause.DETECTOR_MISSING);

        // a drawer check that finishes after the switch read off covers nothing
        long n2 = on2 + 600_000L;
        Detector.Track live = new Detector.Track();
        live.observe(n2 - 60_000L, "running", "9001", "14000000000");
        live.observe(n2, "running", "9001", "14000000000");
        Guard g2 = new Guard();
        Armed armed = Armed.withSwitch(Armed.withDetector(Armed.of(n2, START, "726", d, "726", 2, 0, true, false), n2,
                START, live), "", 1, 0, n2, START);
        Guard.Step c = g2.tick(NuiState.of("ok", "stopped", true), armed, true, n2);
        ok("drawer check started while on (" + armed + ")", armed.armed() && c.check && !c.blank);
        Armed offNow = Armed.withSwitch(armed, "", 0, 0, n2 + 1_000L, START);
        g2.tick(NuiState.of("ok", "stopped", true), offNow, true, n2 + 1_000L);
        g2.done(out(EnforceResult.EYE_FOLLOW), n2 + 1_100L);
        boolean b2 = g2.blanked();
        for (long u = n2 + 2_000L; u < n2 + 70_000L; u += 1000) {
            Guard.Step y = g2.tick(NuiState.of("ok", "stopped", true), offNow, true, u);
            b2 |= y.check || g2.blanked();
        }
        ok("drawer check finished after the switch off: no BLANKED_MASK, no further check", !b2);
    }

    /** the text of string key in a strings.xml */
    private static String text(String xml, String key) {
        Matcher m = Pattern.compile("<string name=\"" + key + "\">([^<]*)</string>").matcher(xml);
        return m.find() ? m.group(1) : "";
    }

    /** the last sentence of a text (after its last full stop that ends a sentence), trimmed */
    private static String lastSentence(String t) {
        String x = t.trim();
        int i = Math.max(Math.max(x.lastIndexOf(". ", x.length() - 2), x.lastIndexOf("\u3002", x.length() - 2)),
                x.lastIndexOf("\uff1a", x.length() - 2));
        return i < 0 ? x : x.substring(i + 1).trim();
    }

    private static void coverCard() {
        ok("card: only for a text", CoverCard.card("x") && !CoverCard.card(null) && !CoverCard.card(" "));
    }

    private static Armed fin(long now, String start, String pidNow, long stoppedAt, String pidAtStop, int state,
                             boolean gaveUp) {
        return Armed.of(now, start, pidNow, stoppedAt, pidAtStop, state, state < 0 ? Handshake.READ_TRIES : 0,
                state >= 0, gaveUp);
    }

    // ------------------------------------------------------------------ Handshake
    static class FakeEnv implements Handshake.Env {
        final List<String> calls = new ArrayList<>();
        final java.util.Map<String, String> store = new java.util.HashMap<>();
        long t = 10_000L;
        long bootanimUntil = 25_000L, unlockAt = 20_000L;
        int connectFailsUntil = 0, state = 0;
        String boot = "b1", pid = "453";
        int failD = 0;
        boolean refuseD, refused;

        @Override public boolean connect() { calls.add("connect"); return t >= connectFailsUntil; }
        @Override public boolean refused() { return refused; }
        @Override public boolean bootanimRunning() { return t < bootanimUntil; }
        @Override public boolean userUnlocked() { return t >= unlockAt; }
        @Override public long now() { return t; }
        @Override public void sleep(long ms) { t += ms; }
        @Override public String bootId() { return boot; }
        @Override public String stored(String k) { return store.get(k); }
        @Override public void store(String k, String v) { store.put(k, v); }
        @Override public String vendorPid() { return pid; }
        @Override public void log(String m) { }
        int failReads = 0, badReads = 0;
        @Override public int bootAnimState() {
            if (failReads > 0) { failReads--; calls.add("33!"); throw new IllegalStateException("binder: process died"); }
            if (badReads > 0) { badReads--; calls.add("33=-1"); return -1; }
            calls.add("33");
            return state;
        }
        @Override public void bootAnimRunning() { calls.add("32(1)@" + (bootanimRunning() ? "anim" : "noanim")); state = 1; }
        @Override public void systemUiReady() { calls.add("36(1)"); }
        @Override public boolean bootCompletedEarly() { calls.add("2(0)"); return true; }
        @Override public void bootAnimStopped() throws Exception {
            if (failD > 0) { failD--; calls.add("32(2)!"); throw new IllegalStateException("binder"); }
            calls.add("32(2)@" + (bootanimRunning() ? "anim" : "stopped"));
            if (refuseD) throw new Handshake.Refused("bad reply");
            state = 2;
        }
        @Override public boolean bootCompletedLate() {
            calls.add("2(1)@" + (userUnlocked() && !bootanimRunning() ? "unlocked+stopped" : "early"));
            return true;
        }

        String hal() {
            List<String> h = new ArrayList<>();
            for (String c : calls) if (!c.equals("connect")) h.add(c);
            return h.toString();
        }
    }

    private static void handshake() {
        FakeEnv e = new FakeEnv();
        Handshake.Status st = new Handshake.Status();
        ok("handshake runs", new Handshake(e, st).run());
        ok("handshake: stock order A B C, wait, D, wait unlock, E, read back (" + e.hal() + ")",
                e.hal().equals("[33, 32(1)@anim, 36(1), 2(0), 32(2)@stopped, 2(1)@unlocked+stopped, 33]"));
        ok("handshake: D time recorded after the boot animation", st.stoppedAt >= e.bootanimUntil && !st.gaveUp);
        ok("handshake: pid at D recorded", "453".equals(st.pidAtStop));
        ok("handshake: 33 read back 2", st.state == 2);
        ok("handshake: armed from its status", Armed.of(e.t, "4000000000", "453", st).kind == ArmState.ARMED);

        // the same boot again (process restart): nothing replayed, the D record restored
        FakeEnv e2 = new FakeEnv();
        e2.store.putAll(e.store);
        e2.t = 60_000L;
        e2.state = 2;
        Handshake.Status st2 = new Handshake.Status();
        new Handshake(e2, st2).run();
        ok("restart in the same boot: only the read back (" + e2.hal() + ")", e2.hal().equals("[33]"));
        ok("restart in the same boot: D time restored", st2.stoppedAt == st.stoppedAt && "453".equals(st2.pidAtStop));

        // a new boot id: everything again
        FakeEnv e3 = new FakeEnv();
        e3.store.putAll(e.store);
        e3.boot = "b2";
        new Handshake(e3, new Handshake.Status()).run();
        ok("new boot: whole handshake again", e3.hal().startsWith("[33, 32(1)@anim, 36(1), 2(0), 32(2)@stopped"));

        // boot animation already gone: no A
        FakeEnv e4 = new FakeEnv();
        e4.bootanimUntil = 0;
        new Handshake(e4, new Handshake.Status()).run();
        ok("no boot animation: A skipped (" + e4.hal() + ")", e4.hal().equals("[36(1), 2(0), 32(2)@stopped, 2(1)@unlocked+stopped, 33]"));

        // the vendor already reads 2 while the animation runs: A is not sent (never 1 after 2)
        FakeEnv e4b = new FakeEnv();
        e4b.state = 2;
        new Handshake(e4b, new Handshake.Status()).run();
        ok("33 already 2: no 32(1) (" + e4b.hal() + ")", !e4b.hal().contains("32(1)") && e4b.hal().startsWith("[33, 36(1)"));

        // D fails twice, then gets through
        FakeEnv e5 = new FakeEnv();
        e5.failD = 2;
        Handshake.Status st5 = new Handshake.Status();
        new Handshake(e5, st5).run();
        ok("D retried until delivered", e5.hal().contains("32(2)!, 32(2)!, 32(2)@stopped") && st5.stoppedAt > 0 && !st5.gaveUp);

        // D never gets through: gave up, not armed
        FakeEnv e6 = new FakeEnv();
        e6.failD = 99;
        Handshake.Status st6 = new Handshake.Status();
        new Handshake(e6, st6).run();
        ok("D undeliverable: 5 tries, gave up", count(e6.hal(), "32(2)!") == Handshake.MAX_TRIES && st6.gaveUp && st6.stoppedAt < 0);
        ok("D undeliverable: not stored for the boot", e6.store.get(Handshake.K_LATE) == null);
        ok("D undeliverable: not armed", Armed.of(e6.t, "4000000000", "453", st6).notArmed());

        // D refused: not repeated, state decides
        FakeEnv e7 = new FakeEnv();
        e7.refuseD = true;
        Handshake.Status st7 = new Handshake.Status();
        new Handshake(e7, st7).run();
        ok("D refused: sent once", count(e7.hal(), "32(2)") == 1);
        ok("D refused: 33 not 2 -> not armed", Armed.of(e7.t, "4000000000", "453", st7).notArmed());

        // services never come up
        FakeEnv e8 = new FakeEnv();
        e8.connectFailsUntil = Integer.MAX_VALUE;
        Handshake.Status st8 = new Handshake.Status();
        ok("no services: run returns false", !new Handshake(e8, st8).run());
        ok("no services: nothing sent, gave up", e8.hal().equals("[]") && st8.gaveUp);
        ok("no services: the whole wait", e8.t > 10_000L + Handshake.CONNECT_MAX_MS);

        // another interface than this app knows (the guard of lumen-hal): no wait, not armed, so the picture is covered
        FakeEnv e10 = new FakeEnv();
        e10.connectFailsUntil = Integer.MAX_VALUE;
        e10.refused = true;
        Handshake.Status st10 = new Handshake.Status();
        ok("refused services: run returns false", !new Handshake(e10, st10).run());
        ok("refused services: nothing sent, gave up at once", e10.hal().equals("[]") && st10.gaveUp && e10.t == 10_000L);
        ok("refused services: not armed", Armed.of(e10.t, "4000000000", "453", st10).notArmed());

        // boot animation stuck: D after the 180 s cap
        FakeEnv e9 = new FakeEnv();
        e9.bootanimUntil = Long.MAX_VALUE;
        Handshake.Status st9 = new Handshake.Status();
        new Handshake(e9, st9).run();
        ok("stuck boot animation: D after the cap", e9.hal().contains("32(2)@anim")
                && st9.stoppedAt - 10_000L >= Handshake.BOOTANIM_MAX_MS);

        // recheck reads 33 again
        e.state = 1;
        new Handshake(e, st).recheck();
        ok("recheck: 33 read again", st.state == 1);
        ok("recheck: real 1 -> not armed", Armed.of(e.t, "4000000000", "453", st).notArmed());

        // one unreadable 33 after D (binder failure), then 2: read again 3 s later, ARMED
        // the first 33 (before A) is fine; the read after E fails once
        FakeEnv e11 = new FakeEnv() {
            int reads;
            @Override public int bootAnimState() {
                if (++reads == 2) { calls.add("33!"); throw new IllegalStateException("binder: process died"); }
                calls.add("33");
                return state;
            }
        };
        Handshake.Status st11 = new Handshake.Status();
        new Handshake(e11, st11).run();
        ok("one unreadable read after D, then 2: read again (" + e11.hal() + ")",
                e11.hal().endsWith("2(1)@unlocked+stopped, 33!, 33]"));
        ok("one unreadable read after D, then 2: state 2, counter reset", st11.state == 2 && st11.unreadable == 0
                && st11.seen);
        ok("one unreadable read after D, then 2: ARMED", Armed.of(e11.t, "4000000000", "453", st11).kind
                == ArmState.ARMED);
        // -1 as a value counts the same
        FakeEnv e12 = new FakeEnv() {
            int reads;
            @Override public int bootAnimState() {
                if (++reads == 2) { calls.add("33=-1"); return -1; }
                calls.add("33");
                return state;
            }
        };
        Handshake.Status st12 = new Handshake.Status();
        new Handshake(e12, st12).run();
        ok("33 answers -1 once after D, then 2: ARMED", st12.state == 2 && Armed.of(e12.t, "4000000000", "453", st12).kind
                == ArmState.ARMED);

        // unreadable past the budget: READ_TRIES reads READ_RETRY_MS apart, then NOT_ARMED
        FakeEnv e13 = new FakeEnv() {
            int reads;
            @Override public int bootAnimState() {
                if (++reads >= 2) { calls.add("33!"); throw new IllegalStateException("binder"); }
                calls.add("33");
                return state;
            }
        };
        Handshake.Status st13 = new Handshake.Status();
        new Handshake(e13, st13).run();
        ok("unreadable: exactly READ_TRIES reads after E (" + e13.hal() + ")", count(e13.hal(), "33!") == Handshake.READ_TRIES);
        ok("unreadable: state -1, budget spent", st13.state == -1 && st13.unreadable == Handshake.READ_TRIES && !st13.seen);
        ok("unreadable: NOT_ARMED", Armed.of(e13.t, "4000000000", "453", st13).notArmed());
        ok("unreadable: retries take READ_TRIES-1 pauses (about 12 s)", Handshake.READ_RETRY_MS * (Handshake.READ_TRIES - 1)
                >= 10_000L && Handshake.READ_RETRY_MS * (Handshake.READ_TRIES - 1) <= 15_000L);
        int before = count(e13.hal(), "33!");
        new Handshake(e13, st13).recheck();
        ok("unreadable: after the budget a recheck reads once", count(e13.hal(), "33!") == before + 1
                && Armed.of(e13.t, "4000000000", "453", st13).notArmed());

        // a recheck long after boot unreadable once: PENDING meanwhile (not a blank), then 2 again
        FakeEnv e14 = new FakeEnv();
        Handshake.Status st14 = new Handshake.Status();
        Handshake h14 = new Handshake(e14, st14);
        h14.run();
        e14.failReads = 1;
        h14.recheck();
        ok("recheck unreadable once, then 2: state 2 again", st14.state == 2 && st14.unreadable == 0
                && e14.hal().endsWith("33, 33!, 33]"));
        st14.state = -1;
        st14.unreadable = 1;
        ok("recheck unreadable once (between the reads): PENDING", Armed.of(e14.t + 600_000L, "4000000000", "453", st14).kind
                == ArmState.PENDING);
    }

    private static void enforceBlank() {
        FakeHal h = new FakeHal(0);
        Enforce.Outcome o = Enforce.run(h, true);
        ok("blank: read, cover, read, then the mode for the log only (" + h.calls + ")",
                h.calls.toString().equals("[read, cover, read, 127]"));
        ok("blank: SWITCHED, picture covered, mode untouched", o.result == EnforceResult.SWITCHED && !h.light && h.mode == 0);

        h = new FakeHal(1);
        h.light = false;
        o = Enforce.run(h, true);
        ok("blank already: ALREADY_SAFE, no second cover", o.result == EnforceResult.ALREADY_SAFE
                && h.calls.toString().equals("[read, 127]"));

        h = new FakeHal(1);
        h.lightOffTakes = false;
        o = Enforce.run(h, true);
        ok("blank: picture still shown after the cover -> NOT_ACCEPTED", o.result == EnforceResult.NOT_ACCEPTED);

        h = new FakeHal(1);
        h.lightOffReturns = false;
        o = Enforce.run(h, true);
        ok("blank: cover says false -> NOT_ACCEPTED", o.result == EnforceResult.NOT_ACCEPTED);

        h = new FakeHal(0);
        h.lightFails = new IllegalStateException("no window");
        o = Enforce.run(h, true);
        ok("blank: read fails -> HAL_ERROR", o.result == EnforceResult.HAL_ERROR);

        h = new FakeHal(0);
        h.readFails = new IllegalStateException("no service");
        o = Enforce.run(h, true);
        ok("blank: the mode read failing does not spoil a confirmed cover", o.result == EnforceResult.SWITCHED);

        h = new FakeHal(0);
        o = Enforce.run(h, false);
        ok("no blank: cover untouched", !h.calls.contains("read") && !h.calls.contains("cover"));
    }

    private static void guardBlank() {
        Armed armedOk = fin(60_000L, START, "453", 24_000L, "453", 2, false);
        Armed notArmed = fin(60_000L, START, "453", 24_000L, "453", 1, false);
        Armed pending = fin(10_000L, START, "453", -1, "", -1, false);

        Guard g = new Guard();
        boolean any = false;
        for (long t = 0; t < 200_000; t += 1000) any |= g.tick(OKS, armedOk, true, t) != Guard.Step.NONE;
        ok("drawer ok + armed: nothing", !any);

        g = new Guard();
        any = false;
        for (long t = 0; t < 20_000; t += 1000) any |= g.tick(PEND, pending, false, t) != Guard.Step.NONE;
        ok("pending: nothing", !any);

        // drawer ok but detection not armed: a blank check at once, BLANKED told after the notice delay
        g = new Guard();
        Guard.Step st = g.tick(OKS, notArmed, true, 0);
        ok("not armed with a running drawer: check at once, with blank", st.check && st.blank);
        st = g.done(out(EnforceResult.SWITCHED), 1000);
        ok("not armed: BLANKED waits for the notice delay", st.notice == null);
        String n = "-";
        for (long t = 1000; t < 20_000; t += 1000) {
            Guard.Step x = g.tick(OKS, notArmed, true, t);
            if (x.notice != null) { n = x.notice + "@" + t; break; }
        }
        ok("not armed: BLANKED told once (" + n + ")", n.equals("BLANKED@10000"));
        boolean again = false;
        for (long t = 20_000; t < 59_000; t += 1000) again |= g.tick(OKS, notArmed, true, t).check;
        ok("not armed: no check before the recheck time", !again);
        st = g.tick(OKS, notArmed, true, 61_000);
        ok("not armed: recheck after 60 s, still with blank", st.check && st.blank);
        g.done(out(EnforceResult.ALREADY_SAFE), 61_500);
        boolean told = false;
        for (long t = 62_000; t < 200_000; t += 1000) {
            Guard.Step x = g.tick(OKS, notArmed, true, t);
            told |= x.notice != null;
            if (x.check) told |= g.done(out(EnforceResult.ALREADY_SAFE), t).notice != null;
        }
        ok("not armed: BLANKED not told twice", !told);
        // PENDING later (33 unreadable for a while) does not end the blank episode
        Armed unread = Armed.of(200_000L, START, "453", 24_000L, "453", -1, 1, true, false);
        ok("unreadable recheck is PENDING", unread.kind == ArmState.PENDING);
        boolean chk = false, rest = false;
        for (long t = 200_000; t < 400_000; t += 1000) {
            Guard.Step x = g.tick(OKS, unread, true, t);
            if (x.check) { chk = x.blank; rest |= x.restore; g.done(out(EnforceResult.ALREADY_SAFE), t); }
        }
        ok("blank episode stays while PENDING (checks keep blanking, no restore)", chk && !rest && g.blanked());
        // ARMED with the drawer not running does not restore either
        rest = false;
        for (long t = 400_000; t < 600_000; t += 1000) {
            Guard.Step x = g.tick(MISS, armedOk, true, t);
            if (x.check) { rest |= x.restore || !x.blank; g.done(out(EnforceResult.ALREADY_SAFE), t); }
        }
        ok("armed but drawer missing: no restore, checks keep blanking", !rest && g.blanked());

        // a drawer episode turns into a blank one: the old check does not count
        g = new Guard();
        st = g.tick(MISS, armedOk, true, 0);
        ok("drawer missing, armed: check without blank", st.check && !st.blank);
        g.tick(MISS, notArmed, true, 500);
        st = g.done(out(EnforceResult.ALREADY_SAFE), 800);
        st = g.tick(MISS, notArmed, true, 1000);
        ok("became not armed while a mode-only check ran: blank check at once", st.check && st.blank);
        g.done(out(EnforceResult.SWITCHED), 1200);
        String seen = "";
        for (long t = 2000; t < 20_000; t += 1000) {
            Guard.Step x = g.tick(MISS, notArmed, true, t);
            if (x.notice != null) seen += x.notice + ",";
        }
        ok("drawer then not armed: BLANKED told (" + seen + ")", seen.equals("BLANKED,"));

        // blank fails: FAILED told after 3 tries
        g = new Guard();
        long t = 0;
        String f = "";
        for (int i = 0; i < 3; i++) {
            t = nextCheckArmed(g, notArmed, t);
            Guard.Step x = g.done(out(EnforceResult.HAL_ERROR), t);
            if (x.notice != null) f += x.notice + ",";
        }
        for (long u = t; u < t + 20_000; u += 1000) {
            Guard.Step x = g.tick(OKS, notArmed, true, u);
            if (x.notice != null) f += x.notice + ",";
            if (x.check) g.done(out(EnforceResult.HAL_ERROR), u);
        }
        ok("blank fails: FAILED told (" + f + ")", f.startsWith("FAILED"));

        // the eye-protection switch off: nothing to guard (stock), no blank check, nothing told
        Armed off = Armed.withSwitch(armedOk, "", 0, 0, 60_000L, START);
        ok("switch off: OFF", off.off());
        g = new Guard();
        st = g.tick(OKS, off, true, 0);
        ok("switch off: no check at once", !st.check && !st.blank && st.notice == null);
        boolean offAny = false;
        for (long u = 1000; u < 300_000; u += 1000) {
            Guard.Step x = g.tick(OKS, off, true, u);
            offAny |= x.check || x.notice != null || g.blanked() || g.coverWanted();
        }
        ok("switch off: 5 min without a check, a cover or a notice", !offAny);
        // with the drawer gone too (stock draws no mask while protection is off)
        g = new Guard();
        offAny = false;
        for (long u = 0; u < 120_000; u += 1000) {
            Guard.Step x = g.tick(NuiState.of("missing", "stopped", true), off, true, u);
            offAny |= x.check || x.notice != null || g.blanked();
        }
        ok("switch off, drawer missing: no episode either", !offAny);

        // a drawer-only episode, then the switch reads off: the episode ends, no further check
        g = new Guard();
        st = g.tick(NuiState.of("ok", "stopped", true), armedOk, true, 0);
        g.done(out(EnforceResult.ALREADY_SAFE), 100);
        offAny = false;
        for (long u = 1000; u < 200_000; u += 1000) {
            Guard.Step x = g.tick(NuiState.of("ok", "stopped", true), off, true, u);
            offAny |= x.check;
        }
        ok("drawer episode, then switch off: no more checks", st.check && !offAny);
        // off and on again while the drawer is missing: a new episode, the drawer is checked again at once
        g = new Guard();
        NuiState gone = NuiState.of("missing", "stopped", true);
        Guard.Step a1 = g.tick(gone, armedOk, true, 0);
        g.done(out(EnforceResult.ALREADY_SAFE), 100);
        g.tick(gone, off, true, 1_000);
        g.tick(gone, off, true, 2_000);
        Guard.Step a2 = g.tick(gone, armedOk, true, 3_000);
        ok("off and on again, drawer missing: checked again at once, not after RECHECK_MS", a1.check && a2.check
                && !a2.blank);

        // the Lumen card model (RS30 fifo stub): no drawer episode, and a blank restores once detection is armed
        g = new Guard();
        NuiState cardModel = NuiState.of("", "", "ready", true);
        ok("card model: no drawer episode", !g.tick(cardModel, armedOk, true, 0).check);
        g.tick(cardModel, notArmed, true, 1_000);
        g.done(out(EnforceResult.SWITCHED), 1_100);
        boolean back = false;
        for (long u = 2_000; u < 40_000 && !back; u += 1000) {
            Guard.Step x = g.tick(cardModel, armedOk, true, u);
            if (x.check && x.restore) back = true;
        }
        ok("card model: a blank restores once detection is armed again", back);

        // a blank for another reason, then the user turns protection off: the cover goes after RESTORE_AFTER ticks
        g = new Guard();
        g.tick(OKS, notArmed, true, 0);
        g.done(out(EnforceResult.SWITCHED), 100);
        String all = "";
        for (long u = 1000; u < 20_000; u += 1000) { String x = note(g.tick(OKS, notArmed, true, u)); if (!x.equals("-")) all += x + ","; }
        ok("blank for another reason: BLANKED told (" + all + ")", all.equals("BLANKED:OK,") && g.blanked());
        Guard.Step r1 = g.tick(OKS, off, true, 20_000);
        Guard.Step r2 = g.tick(OKS, off, true, 21_000);
        ok("switch off over a blank: restore after RESTORE_AFTER ticks", !r1.check && r2.check && r2.restore && !r2.blank);
        Guard.Step r3 = g.done(new Enforce.Outcome(EnforceResult.SWITCHED, "test"), 21_100);
        ok("switch off over a blank: cover gone, card dismissed, no notice", r3.dismiss && r3.notice == null && !g.blanked()
                && !g.coverWanted());
        any = false;
        for (long u = 22_000; u < 120_000; u += 1000) {
            Guard.Step x = g.tick(OKS, off, true, u);
            any |= x.check || x.notice != null || g.blanked();
        }
        ok("switch off over a blank: stays uncovered", !any);
        // a failed restore while off: blank check at once (fail closed), the next restore a minute later
        g = new Guard();
        g.tick(OKS, notArmed, true, 0);
        g.done(out(EnforceResult.SWITCHED), 100);
        g.tick(OKS, off, true, 1_000);
        Guard.Step f1 = g.tick(OKS, off, true, 2_000);
        g.done(out(EnforceResult.HAL_ERROR), 2_100);
        ok("failed restore while off: still blanked", f1.restore && g.blanked());
    }

    private static void enforceRestore() {
        // the cover is this app's own window: the restore always removes it and reads back
        FakeHal h = new FakeHal(1);
        Enforce.Outcome b = Enforce.run(h, true);
        ok("blank keeps the first read (picture shown)", Boolean.TRUE.equals(b.lightBefore) && !h.light);
        h.calls.clear();
        Enforce.Outcome o = Enforce.restore(h);
        ok("restore: read, uncover, read (" + h.calls + ")", h.calls.toString().equals("[read, uncover, read]"));
        ok("restore: SWITCHED, picture shown", o.result == EnforceResult.SWITCHED && h.light);
        ok("restore: mode never touched", h.mode == 1 && !h.calls.contains("127"));

        h = new FakeHal(1);
        h.light = false;
        b = Enforce.run(h, true);
        ok("blank of a picture already covered keeps covered", Boolean.FALSE.equals(b.lightBefore));
        h.calls.clear();
        o = Enforce.restore(h);
        ok("restore removes the cover whatever was read before the blank", o.result == EnforceResult.SWITCHED && h.light);

        h = new FakeHal(1);
        o = Enforce.restore(h);
        ok("restore with the picture shown: one read, nothing else", o.result == EnforceResult.ALREADY_SAFE
                && h.calls.toString().equals("[read]"));

        h = new FakeHal(1);
        h.light = false;
        h.lightBackTakes = false;
        o = Enforce.restore(h);
        ok("restore: still covered after uncover -> NOT_ACCEPTED", o.result == EnforceResult.NOT_ACCEPTED);

        h = new FakeHal(1);
        h.light = false;
        h.lightBackReturns = false;
        o = Enforce.restore(h);
        ok("restore: uncover says false -> NOT_ACCEPTED", o.result == EnforceResult.NOT_ACCEPTED);

        h = new FakeHal(1);
        h.light = false;
        h.lightBackFails = new IllegalStateException("main thread gone");
        o = Enforce.restore(h);
        ok("restore: uncover fails -> HAL_ERROR", o.result == EnforceResult.HAL_ERROR);

        h = new FakeHal(1);
        h.lightFails = new IllegalStateException("no window");
        b = Enforce.run(h, true);
        ok("blank: read fails -> no value kept", b.lightBefore == null);

        h = new FakeHal(0);
        Enforce.run(h, true);
        Enforce.run(h, false);
        ok("blank and mode checks never uncover", !h.calls.contains("uncover"));
    }

    /** Runs a blank to the point where the light is off (done with lightBefore = on); returns the time. */
    private static long blankNow(Guard g, Armed notArmed, long t) {
        Guard.Step st = g.tick(OKS, notArmed, true, t);
        ok("blank check at " + t, st.check && st.blank && !st.restore);
        g.done(new Enforce.Outcome(EnforceResult.SWITCHED, "cover: picture shown, cover -> true, picture covered", true),
                t + 100);
        return t + 1000;
    }

    private static void guardRestore() {
        Armed armedOk = Armed.of(60_000L, START, "453", 24_000L, "453", 2, 0, true, false);
        Armed notArmed = Armed.of(60_000L, START, "453", 24_000L, "453", 1, 0, true, false);
        Armed pidGone = Armed.of(60_000L, START, "999", 24_000L, "453", 2, 0, true, false);
        ok("pid change is NOT_ARMED", pidGone.notArmed());
        ok("RESTORE_AFTER is 2", Guard.RESTORE_AFTER == 2);

        // blank, then ARMED once: nothing; ARMED twice: the restore with the light value before the blank
        Guard g = new Guard();
        long t = blankNow(g, notArmed, 0);
        Guard.Step st = g.tick(OKS, armedOk, true, t);
        ok("ARMED once after the blank: no restore yet", !st.check);
        st = g.tick(OKS, armedOk, true, t + 1000);
        ok("ARMED twice: restore check", st.check && st.restore && !st.blank);
        ok("restore gets the light value read before the blank (on)", Boolean.TRUE.equals(st.lightBefore));
        ok("no second check while the restore runs", !g.tick(OKS, armedOk, true, t + 2000).check);
        st = g.done(new Enforce.Outcome(EnforceResult.SWITCHED, "light: 67 -> off, 66(true) -> true, 67 -> on"),
                t + 2500);
        ok("restored: dismiss the notice, blank over", st.dismiss && !g.blanked());
        boolean any = false;
        for (long u = t + 3000; u < t + 300_000; u += 1000) any |= g.tick(OKS, armedOk, true, u) != Guard.Step.NONE;
        ok("restored and armed: nothing more", !any);

        // then a pid change of xgimi_middle: blank again, BLANKED told again
        long u0 = t + 300_000;
        st = g.tick(OKS, pidGone, true, u0);
        ok("ARMED then pid change: blank again at once", st.check && st.blank && !st.restore);
        st = g.done(new Enforce.Outcome(EnforceResult.SWITCHED, "light", true), u0 + 100);
        String seen = note(st);
        for (long u = u0 + 1000; u < u0 + 20_000 && seen.equals("-"); u += 1000) seen = note(g.tick(OKS, pidGone, true, u));
        ok("blank again: BLANKED told again (" + seen + ")", seen.startsWith("BLANKED"));
        ok("blank again: latched", g.blanked());

        // a BLANKED notice not shown yet (before the notice delay) is dropped by the restore
        g = new Guard();
        g.tick(PEND, notArmed, false, 0);
        g.done(new Enforce.Outcome(EnforceResult.SWITCHED, "light", true), 100);
        g.tick(OKS, armedOk, false, 1000);
        st = g.tick(OKS, armedOk, false, 2000);
        ok("early blank, armed twice before boot completed: restore", st.check && st.restore);
        st = g.done(out(EnforceResult.SWITCHED), 2100);
        ok("early restore: dismiss", st.dismiss);
        any = false;
        for (long u = 3000; u < 60_000; u += 1000) any |= g.tick(OKS, armedOk, true, u).notice != null;
        ok("early restore: the pending BLANKED is never shown", !any);

        // ARMED, NOT_ARMED, ARMED: the streak starts again (2 in a row needed)
        g = new Guard();
        t = blankNow(g, notArmed, 0);
        g.tick(OKS, armedOk, true, t);
        st = g.tick(OKS, notArmed, true, t + 1000);
        ok("streak broken: no restore", !st.restore);
        st = g.tick(OKS, armedOk, true, t + 2000);
        ok("one ARMED after the break: no restore", !st.restore);
        st = g.tick(OKS, armedOk, true, t + 3000);
        ok("second ARMED in a row: restore", st.check && st.restore);

        // restore fails: blank check at once, the next restore a minute later
        g.done(out(EnforceResult.NOT_ACCEPTED), t + 3500);
        st = g.tick(OKS, armedOk, true, t + 4000);
        ok("restore failed: blank check at once", st.check && st.blank && !st.restore);
        g.done(new Enforce.Outcome(EnforceResult.ALREADY_SAFE, "light: 67 -> off", false), t + 4100);
        long when = -1;
        for (long u = t + 5000; u < t + 200_000; u += 1000) {
            Guard.Step x = g.tick(OKS, armedOk, true, u);
            if (x.check && x.restore) { when = u; break; }
            if (x.check) g.done(out(EnforceResult.ALREADY_SAFE), u);
        }
        ok("restore failed: next restore after RECHECK_MS (" + when + ")", when >= t + 3500 + Guard.RECHECK_MS
                && when <= t + 3500 + Guard.RECHECK_MS + 2000);

        // detection lost while the restore ran: not over, blank check at once
        g = new Guard();
        t = blankNow(g, notArmed, 0);
        g.tick(OKS, armedOk, true, t);
        st = g.tick(OKS, armedOk, true, t + 1000);
        ok("restore started", st.restore);
        g.tick(OKS, pidGone, true, t + 2000);
        st = g.done(out(EnforceResult.SWITCHED), t + 2100);
        ok("lost during the restore: no dismiss, still blanked", !st.dismiss && g.blanked());
        st = g.tick(OKS, pidGone, true, t + 3000);
        ok("lost during the restore: blank check at once", st.check && st.blank);

        // the blank's light value is the first one: later blank checks read off (this app turned it off)
        g = new Guard();
        t = blankNow(g, notArmed, 0);
        for (long u = t; u < t + 130_000; u += 1000) {
            Guard.Step x = g.tick(OKS, notArmed, true, u);
            if (x.check) g.done(new Enforce.Outcome(EnforceResult.ALREADY_SAFE, "light: 67 -> off", false), u);
        }
        g.tick(OKS, armedOk, true, t + 131_000);
        st = g.tick(OKS, armedOk, true, t + 132_000);
        ok("restore uses the value before the blank, not a later read (" + st.lightBefore + ")", st.restore
                && Boolean.TRUE.equals(st.lightBefore));
    }

    /** The t6 boot with the fixed rules: D delivered, a tick before the read, an unreadable read, then 2. */
    private static void watchScenario() {
        String t6 = "14552000000";
        Handshake.Status s = new Handshake.Status();
        Guard g = new Guard();
        s.stoppedAt = 48_213L;
        s.pidAtStop = "1113";
        boolean blanked = false;
        long t = 46_000L;
        for (; t < 60_000L; t += 1000) {
            if (t == 49_000L) { s.state = -1; s.unreadable = 1; }                       // 33 unreadable (binder)
            if (t == 52_000L) { s.state = 2; s.unreadable = 0; s.seen = true; }         // read again: 2
            Armed d = Armed.of(t, t6, "1113", t >= 48_213L ? s : new Handshake.Status());
            Guard.Step x = g.tick(t < 50_000L ? PEND : OKS, d, t >= 50_000L, t);
            blanked |= x.check;
        }
        ok("t6 boot: a transient unreadable state never blanks", !blanked && !g.blanked());
    }

    private static long nextCheckArmed(Guard g, Armed d, long t) {
        for (int i = 0; i < 1000; i++, t += 1000) {
            if (g.tick(OKS, d, true, t).check) return t;
        }
        ok("a check within 1000 s", false);
        return -1;
    }

    /** Codes the app must never send: the vendor stores them outside /data (61, 101, 126) or they drive its cover (66). */
    static final int[] NEVER_SEND = {61, 66, 101, 126};

    private static void statics(File app, File devices) throws Exception {
        File src = new File(app, "src/org/lumen/x50/eyeguard");
        String gmpf = gmpfView(src);
        String tsvAll = read(new File(devices, "g0111/research/allowed_x50eyeguard.tsv"));
        for (int c : NEVER_SEND) {
            ok("Gmpf: no Call with DisplayManager code " + c, !Pattern.compile("Iface\\.DISPLAY,\\s*" + c + "\\s*,").matcher(gmpf).find());
            ok("allowed tsv: no row DisplayManager " + c, !Pattern.compile("(?m)^DisplayManager\\t" + c + "\\t").matcher(tsvAll).find());
        }
        ok("Gmpf: no setter of eye protection at all", !gmpf.contains("\"setHumanDetect"));
        // t14: every vendor call result at INFO (tag LumenEye), paced by HalLog (the same class as LumenProjector's)
        // 2026-11-10: the transport is the shared lumen-hal AidlTransport (the same code this app's Gmpf held); the
        // app keeps the allow list, its tag and the guard values, and logs every result as the transport shows it
        String hashes = read(new File(app, "../../vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/GmpfHash.java"));
        String models = read(new File(app, "../../vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/GmpfModel.java"));
        String tport = read(new File(app, "../../vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/AidlTransport.java"));
        ok("Gmpf: every call result logged", tport.contains("                logCall(c, args, show(v));\n                return v;")
                && count(tport, "logCall(c, args, \"error \" + e);") == 3 && tport.contains("logCall(c, args, \"unimplemented\");")
                && tport.contains("String line = LOG.line(c.method(), args, result, SystemClock.elapsedRealtime());")
                && tport.contains("if (line != null) Log.i(tag, line);") && gmpf.contains("TAG = \"LumenEye\"")
                && tport.contains("        if (v == null) return \"done\";") && tport.contains("        return String.valueOf(v);\n")
                && !gmpf.contains("show(") && !gmpf.contains("logCall(") && !gmpf.contains("transact("));
        ok("Gmpf: on the shared transport with the X50 guard", gmpf.contains("final class Gmpf extends AidlTransport<GmpfCall> {")
                && gmpf.contains("super(TAG, GmpfModel.VERSION, GmpfModel.ruleOf(App.bootModel()), Call.GET_INTERFACE_VERSION,")
                && hashes.contains("X50 = \"715affd032170b4d256c28c9bbc3c6cbaf5de492\"") && models.contains("VERSION = 1;")
                && tport.contains("if (Looper.getMainLooper().isCurrentThread()) throw") && tport.contains("ServiceManager.checkService(instance)")
                && !tport.contains("getService(") && tport.contains("if (v != (own == null ? version : own.version) || !(own == null ? rule : own.rule).accepted(h, fw)) {")
                && tport.contains("st.refused = true;"));
        // stock v1.2.54 (stock analysis): its hash is accepted only on that firmware (HashRule)
        ok("GmpfHash: the v1.2.54 hash only through the firmware-bound X50 rule",
                hashes.contains("X50_V1254 = \"ecadd76e79d0cdf0ad9fd7237cba71c772d83729\";")
                && hashes.contains("X50_V1254_FIRMWARE = \"v1.2.54\";")
                && hashes.contains("X50_RULE = new HashRule(X50, X50_V1254_FIRMWARE, X50_V1254, X50_V1338_FIRMWARE, X50_V1338);")
                && hashes.contains("RS30_RULE = new HashRule(RS30);")
                && models.contains("X50_ULTRA(\"g0111\", \"G0111\", GmpfHash.X50_RULE, \"hd_server2\")")
                && gmpf.contains("super(TAG, GmpfModel.VERSION, GmpfModel.ruleOf(App.bootModel()), Call.GET_INTERFACE_VERSION,"));
        String codes54 = read(new File(devices, "g0111/research/aidl_codes_v1254.tsv"));
        ok("aidl_codes_v1254: the v1.2.54 hash", codes54.contains("Interface hash ecadd76e79d0cdf0ad9fd7237cba71c772d83729"));
        // stock v1.3.38 (stock analysis): the v1.2.64 table plus 53 appended methods, its hash only on that firmware
        ok("GmpfHash: the v1.3.38 hash only through the firmware-bound X50 and TITAN rules (the overseas v1.3.38 has the X50 gmpf)",
                hashes.contains("X50_V1338 = \"dda0c216eced6e8f14cbda50c8d2156a5de168f5\";")
                && hashes.contains("X50_V1338_FIRMWARE = \"v1.3.38\";")
                && GmpfModel.ruleOf("G0111").accepted(GmpfHash.X50_V1338, "v1.3.38") && GmpfModel.ruleOf("G0100").accepted(GmpfHash.X50_V1338, "v1.3.38")
                && !GmpfModel.ruleOf("G0111").accepted(GmpfHash.X50_V1338, "v1.2.64") && !GmpfModel.ruleOf("G0111").accepted(GmpfHash.X50_V1338, "v1.2.54")
                && !GmpfModel.ruleOf("G0111").accepted(GmpfHash.X50_V1338, "") && !GmpfModel.ruleOf("G0111").accepted(GmpfHash.X50_V1254, "v1.3.38")
                && GmpfModel.ruleOf("G0111").accepted(GmpfHash.X50, "v1.3.38") && !GmpfModel.ruleOf("G0155").accepted(GmpfHash.X50_V1338, "v1.3.38")
                && GmpfModel.ruleOf("H0062").accepted(GmpfHash.X50_V1338, "v1.3.38") && !GmpfModel.ruleOf("H0062").accepted(GmpfHash.X50_V1338, "v1.2.99"));
        // the TITAN overseas v1.3.44 (stock analysis): its own hash, only through the TITAN rule on v1.3.44
        ok("GmpfHash: the TITAN v1.3.44 hash only on the TITAN v1.3.44",
                hashes.contains("TITAN_V1344 = \"5eae3414edfad2e275214353aac2a3de4093d9bd\";")
                && GmpfModel.ruleOf("H0063").accepted(GmpfHash.TITAN_V1344, "v1.3.44") && GmpfModel.ruleOf("H0061").accepted(GmpfHash.TITAN_V1344, "v1.3.44")
                && !GmpfModel.ruleOf("H0063").accepted(GmpfHash.TITAN_V1344, "v1.3.38") && !GmpfModel.ruleOf("G0111").accepted(GmpfHash.TITAN_V1344, "v1.3.44"));
        ok("test/run.sh checks the allow list against the TITAN v1.3.44 code table too",
                read(new File(app, "test/run.sh")).contains("--codes \"$G/vendors/xgimi/lines/titan/research/aidl_codes_v1344.tsv\""));
        String codes1338 = read(new File(devices, "g0111/research/aidl_codes_v1338.tsv"));
        ok("aidl_codes_v1338: the v1.3.38 hash", codes1338.contains("Interface hash dda0c216eced6e8f14cbda50c8d2156a5de168f5"));
        ok("test/run.sh checks the allow list against the v1.3.38 code table too",
                read(new File(app, "test/run.sh")).contains("--codes \"$G/devices/g0111/research/aidl_codes_v1338.tsv\""));
        ok("test/run.sh checks the allow list against the v1.2.64 AND the v1.2.54 code table",
                read(new File(app, "test/run.sh")).contains("--codes \"$G/devices/g0111/research/aidl_codes.tsv\" --codes \"$G/devices/g0111/research/aidl_codes_v1254.tsv\""));
        String hrule = read(new File(app, "../../vendors/xgimi/modules/lumen-hal/src/org/lumen/hal/HashRule.java"));
        ok("HashRule reads the vendor firmware property", hrule.contains("FIRMWARE_PROP = \"ro.vendor.build.version.incremental\";"));
        ok("transport: the guard asks the rule with the running firmware",
                tport.contains("String fw = SystemProperties.get(HashRule.FIRMWARE_PROP, \"\");")
                && tport.contains("if (v != (own == null ? version : own.version) || !(own == null ? rule : own.rule).accepted(h, fw)) {") && !tport.contains("hash.equals(h)"));
        org.lumen.hal.HashRule rule = new org.lumen.hal.HashRule("715affd032170b4d256c28c9bbc3c6cbaf5de492", "v1.2.54", "ecadd76e79d0cdf0ad9fd7237cba71c772d83729");
        String h64 = "715affd032170b4d256c28c9bbc3c6cbaf5de492", h54 = "ecadd76e79d0cdf0ad9fd7237cba71c772d83729";
        ok("HashRule: the v1.2.64 hash on every firmware", rule.accepted(h64, "v1.2.64") && rule.accepted(h64, "v1.2.54")
                && rule.accepted(h64, "") && rule.accepted(h64, null));
        ok("HashRule: the v1.2.54 hash only on v1.2.54", rule.accepted(h54, "v1.2.54") && rule.accepted(h54, "v1.2.54 ")
                && !rule.accepted(h54, "v1.2.64") && !rule.accepted(h54, "") && !rule.accepted(h54, null)
                && !rule.accepted(h54, "v1.2.5") && !rule.accepted(h54, "v1.2.540") && !rule.accepted(h54, "1.2.54"));
        ok("HashRule: any other hash nowhere", !rule.accepted("908de964b7da427ad21df846e629b80ffdc183ab", "v1.2.54")
                && !rule.accepted(null, "v1.2.54") && !rule.accepted("", "v1.2.64") && !rule.accepted(h54.toUpperCase(), "v1.2.54"));
        ok("HashRule: malformed rules refused", ruleRefused("x") && ruleRefused(h64, "v1.2.54") && ruleRefused(h64, "1.2.54", h54)
                && ruleRefused(h64, "v1.2.54", h64) && ruleRefused(h64, "v1.2.54", h54.toUpperCase()) && ruleRefused(null));
        HalLog hl = new HalLog();
        ok("HalLog: first line, same text skipped, a change logged after the getter gap with the count",
                hl.line("getHumanDetectOnOff", "", "true", 0) != null && hl.line("getHumanDetectOnOff", "", "true", 1000) == null
                && hl.line("getHumanDetectOnOff", "", "false", 2000) == null
                && "hal getHumanDetectOnOff() -> false [2 skipped]".equals(hl.line("getHumanDetectOnOff", "", "false", HalLog.GETTER_GAP_MS)));
        ok("HalLog: the same text again after a minute", hl.line("getHumanDetectOnOff", "", "false", HalLog.GETTER_GAP_MS + HalLog.HEARTBEAT_MS) != null
                && HalLog.HEARTBEAT_MS == 60_000 && HalLog.GETTER_GAP_MS == 5_000);
        ok("Gmpf: written arguments are the five handshake constants", count(gmpf, ".writeInt(") == 5 && count(gmpf, ".writeByte(") == 0
                && count(gmpf, ".writeBoolean(") == 0 && count(gmpf, ".writeString(") == 0);
        ok("Gmpf: 127 and 62 only read", gmpf.contains("call(Call.GET_HUMAN_DETECT_MODE, null, Parcel::readInt)")
                && gmpf.contains("call(Call.GET_HUMAN_DETECT_ON_OFF, null, Parcel::readBoolean)"));
        String enf = read(new File(src, "Enforce.java"));
        ok("Enforce: uncover only in restore", count(enf, "hal.uncoverPicture()") == 1
                && enf.indexOf("hal.uncoverPicture()") > enf.indexOf("static Outcome restore("));
        ok("uncover called only from Enforce", count(read(new File(src, "Watch.java")), "uncoverPicture()") == 1
                && count(read(new File(src, "Guard.java")), "uncover") == 0);
        ok("Gmpf: 32 only with 1 and 2", count(gmpf, "Call.SET_BOOT_ANIM_STATE, p -> p.writeInt(Handshake.BOOT_ANIM_RUNNING)") == 1
                && count(gmpf, "Call.SET_BOOT_ANIM_STATE, p -> p.writeInt(Handshake.BOOT_ANIM_STOPPED)") == 1
                && count(gmpf, "Call.SET_BOOT_ANIM_STATE") == 2);
        ok("Gmpf: 36 only with 1", count(gmpf, "Call.SET_SYSTEM_UI_STATE, p -> p.writeInt(Handshake.SYSTEM_UI_READY)") == 1
                && count(gmpf, "Call.SET_SYSTEM_UI_STATE") == 1);
        ok("Gmpf: 2 only with 0 and 1", count(gmpf, "Call.GO_TO_BOOT_COMPLETED, p -> p.writeInt(Handshake.STAGE_EARLY)") == 1
                && count(gmpf, "Call.GO_TO_BOOT_COMPLETED, p -> p.writeInt(Handshake.STAGE_LATE)") == 1
                && count(gmpf, "Call.GO_TO_BOOT_COMPLETED") == 2);
        ok("handshake constants are the stock values", Handshake.BOOT_ANIM_RUNNING == 1 && Handshake.BOOT_ANIM_STOPPED == 2
                && Handshake.SYSTEM_UI_READY == 1 && Handshake.STAGE_EARLY == 0 && Handshake.STAGE_LATE == 1);
        ok("Armed: window inside the vendor's 3000 x 100 ms", Armed.WINDOW_MS > 0 && Armed.WINDOW_MS <= 300_000L - 30_000L);
        String watch = read(new File(src, "Watch.java"));
        ok("watch logs the armed state through LogPace only (no line every tick)",
                watch.contains("\n            if (logPace.should(LogPace.key(d.kind, d.why), now)) {\n")
                        && !watch.contains("!d.equals(lastArmed)"));
        ok("Watch: blank flag passed to Enforce", watch.contains("Enforce.run(screen, st.blank)"));
        ok("Watch: the stub's state and the eye card wired (RS30 Lumen card)",
                watch.contains("SystemProperties.get(\"sys.lumen.nui_fifo\", \"\"), booted)")
                        && watch.contains("personCard.step(s, SystemProperties.get(PersonCard.PROP, \"\"), guard.blanked(), d != null && d.off())")
                        && watch.contains("if (card != null) showCard(card);")
                        && watch.contains("CoverActivity.say(on ? app.getString(R.string.eye_person) : null)"));
        ok("Watch: restore removes the cover", watch.contains("Enforce.restore(screen)")
                && watch.contains("if (st.check && st.restore)"));
        ok("Watch: Enforce gets the mode getter and the cover, nothing else",
                watch.contains("@Override public int mode() throws Exception { return gmpf.mode(); }")
                && watch.contains("@Override public boolean coverPicture() { return cover.show(); }")
                && watch.contains("@Override public boolean uncoverPicture() { return cover.hide(); }")
                && watch.contains("@Override public boolean pictureShown() { return !cover.shown(); }"));
        ok("Watch: a hidden cover is put back every tick of a confirmed blank",
                watch.contains("apply(guard.tick(s, d, booted, now));\n            if (guard.coverWanted()) cover.ensure();"));
        int edgeAt = watch.indexOf("            swEdge.observe(swNow, now);\n"), decideAt = watch.indexOf("Armed d = Armed.withSwitch(");
        ok("Watch: every 62 value feeds the off-to-on edge before the decision", edgeAt > 0 && decideAt > edgeAt
                && count(watch, "swEdge.observe(") == 1);
        ok("Watch: the switch reader reads 62 only", watch.contains("sWatch.startSwitchReader();")
                && watch.contains("StockSwitch.read(gmpf::humanDetectOn, sw, env);"));
        ok("Watch: the switch decides through Armed.withSwitch (62), the property only goes along for the log",
                watch.contains("String prop = SystemProperties.get(StockSwitch.PROP, \"\");")
                && watch.contains("prop, swNow, sw.unreadable, now, vendorStart);"));
        ok("Watch: a property change wakes the 62 reader", watch.contains(
                "if (StockSwitch.propChanged(lastProp, prop)) switchNow("));
        ok("Watch: the reader waits StockSwitch.nextDelay and can be woken", watch.contains(
                "swLock.wait(StockSwitch.nextDelay(SystemClock.elapsedRealtime(), swFastUntil));")
                && watch.contains("swLock.notifyAll();") && !watch.substring(watch.indexOf("private void startSwitchReader()"),
                        watch.indexOf("private void switchNow(")).contains("SystemClock.sleep(Handshake.RECHECK_MS);"));
        String armSrc = read(new File(src, "Armed.java"));
        int ws = armSrc.indexOf("static Armed withSwitch("), we = armSrc.indexOf("private static Armed stale(");
        ok("Armed.withSwitch: the property never makes NOT_ARMED", ws > 0 && we > ws
                && !armSrc.substring(ws, we).contains("\"true\".equals(p)") && !armSrc.substring(ws, we).contains("p.isEmpty()"));
        int ss = armSrc.indexOf("private static Armed stale("), se = armSrc.indexOf("boolean notArmed()");
        ok("Armed.stale: never changes the kind", ss > 0 && se > ss && !armSrc.substring(ss, se).contains("Kind.NOT_ARMED")
                && !armSrc.substring(ss, se).contains("Kind.PENDING"));
        ok("StockSwitch: the stock property", StockSwitch.PROP.equals("persist.sys.humandetect.enable"));
        ok("Watch: dismiss on the main thread", watch.contains("main.post(Notice::dismissBlanked)"));
        ok("Watch: Guard gets the armed state", watch.contains("guard.tick(s, d, booted, now)"));
        ok("Watch: armed inputs are the vendor start, pid and handshake status",
                watch.contains("\"ro.boottime.xgimi_middle\"") && watch.contains("\"init.svc_debug_pid.xgimi_middle\"")
                && watch.contains("SystemProperties.get(\"init.svc_debug_pid.xgimi_middle\", \"\"), boot), now, vendorStart, swEdge.onAt,\n                    detector),"));
        ok("Watch: the armed decision goes through Armed.withSwitch(Armed.withDetector(", count(watch, "Armed.withDetector(") == 1
                && count(watch, "Armed.of(") == 1 && count(watch, "Armed.withSwitch(") == 1
                && watch.contains("Armed d = Armed.withSwitch(Armed.withDetector(Armed.of("));
        ok("Watch: the detector is observed every tick from init.svc / init.svc_debug_pid / ro.boottime of the model's service",
                watch.contains("\n            if (!detector.inVendor()) {\n                detector.observe(now, SystemProperties.get(\"init.svc.\" + detector.service")
                        && watch.contains("SystemProperties.get(\"init.svc_debug_pid.\" + detector.service")
                        && watch.contains("SystemProperties.get(\"ro.boottime.\" + detector.service")
                        && !watch.contains("Detector.SERVICE"));
        ok("Watch: the detector service comes from this unit's model row",
                watch.contains("private final Detector.Track detector = new Detector.Track(Detector.serviceOf(App.model()));")
                && count(watch, "new Detector.Track(") == 1);
        String appSrc = read(new File(src, "App.java"));
        ok("App.model: the same three properties as Device.fit", appSrc.contains("return GmpfModel.of(SystemProperties.get("
                + "\"ro.lumen.device\", \"\"), bootModel(),\n                SystemProperties.get(\"ro.xgimi.modelname\", \"\"));"));
        String arm = read(new File(src, "Armed.java"));
        ok("Armed: the Status overload passes every field", arm.contains(
                "of(now, vendorStart, pidNow, s.stoppedAt, s.pidAtStop, state, s.unreadable, s.seen, s.gaveUp)"));
        ok("Watch: handshake started with the watch", watch.contains("sWatch.startHandshake();"));
        Matcher m = Pattern.compile("X50 = \"([0-9a-f]{40})\"").matcher(hashes);
        String codes = read(new File(devices, "g0111/research/aidl_codes.tsv"));
        ok("Gmpf: the X50 interface hash of aidl_codes.tsv", m.find() && codes.contains(m.group(1)));
        Matcher r = Pattern.compile("RS30 = \"([0-9a-f]{40})\"").matcher(hashes);
        ok("Gmpf: the RS30 interface hash of its aidl_codes.tsv", r.find()
                && read(new File(devices, "g0155/research/aidl_codes.tsv")).contains(r.group(1)));
        ok("aidl_codes: 62 getHumanDetectOnOff boolean()", codes.contains("DisplayManager\t62\tgetHumanDetectOnOff\tboolean()\t"));
        ok("aidl_codes: 127 getHumanDetectMode int()", codes.contains("DisplayManager\t127\tgetHumanDetectMode\tint()\t"));

        String appJ = read(new File(src, "App.java"));
        int own = appJ.indexOf("case OWN:"), foreign = appJ.indexOf("case FOREIGN:"), idle = appJ.indexOf("default:");
        ok("App: the watch only on Fit.OWN", own >= 0 && foreign > own && appJ.indexOf("Watch.start(c);") > own
                && appJ.indexOf("Watch.start(c);") < foreign);
        ok("App: the cover on Fit.FOREIGN, nothing else", appJ.indexOf("ForeignBlank.start(c);") > foreign
                && appJ.indexOf("ForeignBlank.start(c);") < idle && count(appJ, "ForeignBlank.start(") == 1);
        ok("App: onCreate starts by the fit", appJ.contains("start(this, fit());"));
        String boot = read(new File(src, "BootReceiver.java"));
        ok("BootReceiver: the same switch as App", boot.contains("App.start(c, f);") && !boot.contains("Watch.start(")
                && !boot.contains("ForeignBlank.start("));
        String fb = read(new File(src, "ForeignBlank.java"));
        ok("ForeignBlank: the cover kept up with the reason, never hidden, no vendor call", fb.contains("cover.ensure();")
                && fb.contains("CoverActivity.say(text)") && fb.contains("R.string.eye_foreign")
                && !fb.contains("hide(") && !fb.contains("close(") && !fb.contains("Gmpf") && !fb.contains("Watch.start("));
        File[] all = src.listFiles((d, n) -> n.endsWith(".java"));
        int starts = 0, gmpfs = 0;
        for (File f : all) {
            String s = read(f);
            if (!f.getName().equals("Watch.java")) starts += count(s, "Watch.start(");
            gmpfs += count(s, "new Gmpf(");
            ok(f.getName() + ": no em / en dash", !s.contains("\u2014") && !s.contains("\u2013"));
        }
        ok("Watch.start only from App.start", starts == 1);
        ok("one Gmpf, in Watch", gmpfs == 1 && read(new File(src, "Watch.java")).contains("new Gmpf()"));

        // strings: every folder has every key, one %1$s in the two texts, no dash
        File res = new File(app, "res");
        TreeSet<String> base = keys(read(new File(res, "values/strings.xml")));
        ok("strings: 20 keys", base.size() == 20 && base.contains("eye_blanked_mask") && base.contains("eye_foreign")
                && base.contains("eye_blanked_restart") && base.contains("eye_person"));
        ok("strings: no switch-off card and no turn-on button (stock keeps the picture on when off)",
                !base.contains("eye_switch_off") && !base.contains("eye_enable") && !base.contains("eye_enabling"));
        File[] folders = res.listFiles((d, n) -> n.startsWith("values"));
        ok("strings: 18 folders (default + 17 locales, as LumenProjector)", folders != null && folders.length == 18);
        for (File d : folders) {
            String x = read(new File(d, "strings.xml"));
            ok(d.getName() + ": same keys", keys(x).equals(base));
            ok(d.getName() + ": no em / en dash", !x.contains("\u2014") && !x.contains("\u2013"));
            ok(d.getName() + ": %1$s in the two texts", count(x, "%1$s") == 2);
            ok(d.getName() + ": the one-restart card differs from the restart-the-projector card",
                    !text(x, "eye_blanked_restart").isEmpty() && !text(x, "eye_blanked").contains(text(x, "eye_blanked_restart"))
                    && !text(x, "eye_blanked_restart").contains(lastSentence(text(x, "eye_blanked"))));
        }
        String mf = read(new File(app, "AndroidManifest.xml"));
        ok("manifest: own package, not org.lumen.projector", mf.contains("package=\"org.lumen.x50.eyeguard\""));
        ok("manifest: RECEIVE_BOOT_COMPLETED only", count(mf, "<uses-permission") == 1
                && mf.contains("<uses-permission android:name=\"android.permission.RECEIVE_BOOT_COMPLETED\" />")
                && !mf.contains("EYE_PROTECTION_ON"));
        ok("manifest: defines no permission and exports no new component", !mf.contains("<permission")
                && count(mf, "android:exported=\"true\"") == 1);
        String cov = read(new File(src, "CoverActivity.java"));
        ok("CoverActivity: sends nothing (no broadcast, service, vendor call or property)",
                !cov.contains("sendBroadcast(") && !cov.contains("startService") && !cov.contains("Gmpf")
                && !cov.contains("SystemProperties"));
        ok("CoverActivity: no button on the card", !cov.contains("Button") && !cov.contains("setOnClickListener"));
        ok("CoverActivity: Back still swallowed", cov.contains("if (code == KeyEvent.KEYCODE_BACK) return true;"));
        String notice = read(new File(src, "Notice.java"));
        int nb = notice.indexOf("if (n != GuardNotice.FAILED) {"), nr = notice.indexOf("if (persistentSystem) return;");
        ok("Notice: a blank notice goes on the cover only (no dialog over it, text once)", nb > 0 && nr > nb
                && notice.indexOf("CoverActivity.say(text(app, n, k, c));") > nb && notice.indexOf("CoverActivity.say(text(app, n, k, c));") < nr
                && notice.indexOf("new Intent(app, NoticeActivity.class)") > nr);
        // the BLANKED card names the reason (BlankCause): its own text per reason, in every folder (keys checked above)
        ok("Notice: BLANKED names the cause, one detector restart has its own calm card", notice.contains(
                "case BLANKED: return cause == BlankCause.DETECTOR_RESTARTED ? c.getString(R.string.eye_blanked_restart)\n"
                + "                    : c.getString(R.string.eye_blanked, c.getString(causeRes(cause)));"));
        String en = read(new File(res, "values/strings.xml")), ru = read(new File(res, "values-ru/strings.xml"));
        ok("strings: the one-restart card promises the picture back and asks no restart (en)",
                text(en, "eye_blanked_restart").contains("comes back by itself") && !text(en, "eye_blanked_restart").contains("Restart"));
        ok("strings: the one-restart card promises the picture back and asks no restart (ru)",
                text(ru, "eye_blanked_restart").contains("вернётся само") && !text(ru, "eye_blanked_restart").contains("Перезапустите"));
        ok("strings: the loop card still asks for a restart (en, ru)", text(en, "eye_blanked").endsWith("Restart the projector.")
                && text(ru, "eye_blanked").endsWith("Перезапустите проектор.")
                && text(ru, "eye_reason_detector_unsteady").equals("программа распознавания всё время останавливается"));
        String[][] causeText = {{"NO_ANSWER", "eye_reason_no_answer"}, {"LATE", "eye_reason_late"},
                {"RESTARTED", "eye_reason_restarted"}, {"DETECTOR_MISSING", "eye_reason_detector_missing"},
                {"DETECTOR_UNSTEADY", "eye_reason_detector_unsteady"}};
        for (String[] ct : causeText) {
            ok("Notice: " + ct[0] + " -> " + ct[1], notice.contains("            case " + ct[0] + ": return R.string." + ct[1] + ";")
                    && base.contains(ct[1]));
        }
        int cases = 0;
        for (BlankCause c : BlankCause.values()) if (notice.contains("            case " + c.name() + ": return R.string.eye_reason_")) cases++;
        ok("Notice: every reason but NONE, NOT_CONFIRMED and DETECTOR_RESTARTED (its own card) has its own text",
                cases == BlankCause.values().length - 3 && !notice.contains("case NOT_CONFIRMED:")
                && !notice.contains("case DETECTOR_RESTARTED:")
                && notice.contains("            default: return R.string.eye_reason_detector;"));
        String watchJ = read(new File(src, "Watch.java"));
        ok("Watch: the notice gets the step's cause", watchJ.contains("final BlankCause cause = st.cause;")
                && watchJ.contains("main.post(() -> Notice.show(app, n, why, cause));"));
        String na = read(new File(src, "NoticeActivity.java"));
        ok("NoticeActivity: the cause from the intent", na.contains("getIntent().getStringExtra(Notice.EXTRA_CAUSE), BlankCause.NONE)")
                && na.contains("Notice.text(this, n, k, c)") && notice.contains(".putExtra(EXTRA_CAUSE, c.name())"));
        ok("NoticeActivity: TvFocus button and explicit colours", na.contains("TvFocus.coverButton(ok);")
                && na.contains("title.setTextColor(TvFocus.TITLE);") && na.contains("body.setTextColor(TvFocus.BODY);"));
        // the TV look lives in the shared module lumen-ui (tools/arch/README.md); this app keeps no copy of it
        File ui = new File(devices.getParentFile(), "apps/core/lumen-ui/src/org/lumen/ui");
        String tf = read(new File(ui, "TvFocus.java")), tok = read(new File(ui, "theme/Theme.java"));
        ok("no own TvFocus copy (module lumen-ui), the recipe names the module", !new File(src, "TvFocus.java").exists()
                && read(new File(devices.getParentFile(), "vendors/xgimi/platforms/mt9681/app/LumenEyeGuard.layers")).contains("\nmodule    lumen-ui\n")
                && cov.contains("import org.lumen.ui.TvFocus;") && na.contains("import org.lumen.ui.TvFocus;"));
        int cb = tf.indexOf("    public static void coverButton(Button b) {");
        String coverB = cb > 0 ? tf.substring(cb, tf.indexOf("\n    }\n", cb)) : "";
        ok("TvFocus.coverButton: the button look, focusable in touch mode, padded, 96 design px (48 dp) high",
                coverB.contains("        button(b);") && coverB.contains("b.setFocusableInTouchMode(true);")
                && coverB.contains("b.setPadding(px(b, Theme.Space.BUTTON_PAD_H_TV), 0, px(b, Theme.Space.BUTTON_PAD_H_TV), 0);")
                && coverB.contains("b.setMinHeight(px(b, Theme.Size.PAGE_BUTTON_H_COVER));")
                && coverB.contains("b.setMinimumHeight(px(b, Theme.Size.PAGE_BUTTON_H_COVER));"));
        // t15 (t14 live: the cover button's left edge was cut by the card's padding clip under the 1.04 scale)
        int uc = tf.indexOf("    public static void unclip(View b) {");
        String unclip = uc > 0 ? tf.substring(uc, tf.indexOf("\n    }\n", uc)) : "";
        ok("TvFocus.button unclips the parent and grandparent (cover card, notice column) once in a window",
                tf.contains("        scale(b, b.isFocused());\n        unclip(b);\n    }") && unclip.contains("g.setClipToPadding(false);")
                && unclip.contains("g.setClipChildren(false);") && unclip.contains("b.addOnAttachStateChangeListener("));
        ok("cover: a padded card without a button (the gear opens the menu at eye protection), the notice button is a "
                + "TvFocus button", cov.contains("card.setPadding(pad, dp(Theme.Space.CARD_PAD_V_EYE / 2), pad, dp(Theme.Space.CARD_PAD_V_EYE / 2));") && !cov.contains("Button")
                && !cov.contains("TvFocus.button(") && !cov.contains("TvFocus.coverButton(") && na.contains("col.addView(ok, olp);"));
        ok("TvFocus: focused = accent + white outline, unfocused = dark pill, text colours set", tf.contains(
                "bg.addState(new int[] { android.R.attr.state_focused }, pill(ACCENT, r, w));")
                && tf.contains("bg.addState(new int[0], pill(IDLE, r, 0));") && tf.contains("b.setTextColor(new ColorStateList(")
                && tf.contains("ACCENT = Theme.Color.LUMEN_BLUE") && tok.contains("LUMEN_BLUE = 0xFF3B78E7;")
                && tf.contains("SCALE = Theme.Focus.TV_BUTTON") && tok.contains("TV_BUTTON = 1.04f;"));
        ok("manifest: persistent", mf.contains("android:persistent=\"true\""));
        ok("manifest: direct boot aware (handshake before unlock, as stock)", mf.contains("android:directBootAware=\"true\""));
        ok("manifest: the cover activity, not exported", mf.contains("android:name=\".CoverActivity\"\n            android:exported=\"false\""));
        String tsv = read(new File(devices, "g0111/research/allowed_x50eyeguard.tsv"));
        int rows = 0;
        for (String l : tsv.split("\n")) if (!l.startsWith("#") && !l.trim().isEmpty()) rows++;
        ok("allowed_x50eyeguard.tsv: 8 rows", rows == 8);
    }

    private static TreeSet<String> keys(String xml) {
        TreeSet<String> k = new TreeSet<>();
        Matcher m = Pattern.compile("<string name=\"([a-z_]+)\">").matcher(xml);
        while (m.find()) k.add(m.group(1));
        return k;
    }

    /** Gmpf.java with its allow list (the top-level GmpfCall / GmpfIface) read back in the old nested form, every
     *  HalCodes constant as its number, so the source checks of this test read the calls as before
     *  (vendors/xgimi/tools/hal/check_codes.py holds the names to the stock table). */
    static String gmpfView(File dir) throws Exception {
        String s = read(new File(dir, "Gmpf.java"))
                + read(new File(dir, "GmpfCall.java")).replaceAll("(?m)^(?=.)", "    ")
                + read(new File(dir, "GmpfIface.java")).replaceAll("(?m)^(?=.)", "    ");
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("static final int (\\w+) = (0x[0-9A-Fa-f]+|\\d+);")
                .matcher(read(new File(dir, "HalCodes.java")));
        while (m.find()) s = s.replace("HalCodes." + m.group(1) + ",", m.group(2) + ",");
        return s.replace("AidlTransport<GmpfCall>", "\u0000").replace("GmpfCall", "Call").replace("GmpfIface", "Iface")
                .replace("\u0000", "AidlTransport<GmpfCall>");
    }

    /** the HashRule constructor refuses these arguments */
    static boolean ruleRefused(String base, String... pairs) {
        try {
            new org.lumen.hal.HashRule(base, pairs);
            return false;
        } catch (IllegalArgumentException e) {
            return true;
        }
    }
}
