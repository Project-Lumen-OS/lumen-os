// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.testkit.Check;
import org.lumen.testkit.HalTrace;

import java.util.ArrayList;
import java.util.List;

/**
 * Host checks of the RS30 Ultra Max's own rows: the stock picture sequences (PictureSequences over PictureHal) and the
 * screen displacement page with its pan-tilt head (PanTiltMove over PanTiltHal), with recording fakes held to the
 * argument ranges of Gmpf (the allow list rows of devices/g0111/research/allowed_lumenprojector.tsv).
 *   java org.lumen.x50.projector.Rs30RowsTest
 */
public final class Rs30RowsTest {
    private static final Check CHECK = new Check("Rs30RowsTest");

    static void ok(String what, boolean v) {
        CHECK.ok(what, v);
    }

    /** A vendor with the RS30 picture calls, every argument held to its allow list range. */
    static final class FakePicture implements PictureHal {
        final List<String> log = HalTrace.list();
        int memc = 1, fd = 0, ai = 0, rbe = 0, gamut = PictureHal.GAMUT_NATIVE, aisr = 0, mode = 10;
        /** false: the vendor keeps the old value on a set (a refused write) */
        boolean takes = true;
        /** calls that reached the vendor with an argument outside the allow list (Gmpf would refuse them) */
        int outOfRange;

        @Override public int memcLevel() { log.add("getMemcLevel(0)"); return memc; }
        @Override public boolean memcLevelSet(int level) {
            if (level < MEMC_OFF || level > MEMC_MAX) { outOfRange++; throw new IllegalArgumentException("setMemcLevel " + level); }
            log.add("setMemcLevel(0," + level + ")");
            if (takes) memc = level;
            return true;
        }
        @Override public int fdBoost() { log.add("getFDBoostStatus(0)"); return fd; }
        /** fdStuck: the vendor does not take toggleFDBoost(0, 0), the original frame stays on */
        boolean fdStuck;
        @Override public boolean fdBoostOff() { log.add("toggleFDBoost(0,0)"); if (!fdStuck) fd = 0; return true; }
        /** DisplayManager 57 user_timing_idx and DisplayManager 24 3D format; failReads: both calls fail (the original frame's mutex) */
        int timing = 0, format = PictureSequences.FORMAT_2D;
        boolean failReads;
        @Override public boolean fdBoostOn() { log.add("toggleFDBoost(0,1)"); fd = 1; return true; }
        /**
         * The unit's original frame needs the stock timing step (RealCinema.timingStep: real_cinema_mode off, the TITAN
         * v1.2.99); Mt9681FeaturesTest.Rig sets it from the unit's feature.xml as Gmpf does from the boot model.
         */
        boolean timingStep;
        /** DisplayManager 49: the last timing set (-1 none); timingTakes false = the vendor refuses (IMAX, its VRR open) */
        int outputTiming = -1;
        boolean timingTakes = true;
        /** the 49 transact fails like a dead binder */
        boolean timingFails;
        /** GmTvManager 132 getImaxType() */
        int imaxType = 1;
        @Override public boolean originalTimingStep() { return timingStep; }
        @Override public boolean outputTimingDefault() throws Exception {
            // Gmpf refuses 49 on a unit without the timing step and sends only the value 6 (allow list args:6)
            if (!timingStep) { outOfRange++; throw new IllegalStateException("setOutputTiming without the timing step"); }
            if (timingFails) { log.add("fail(setOutputTiming)"); throw new Exception("49 failed"); }
            log.add("setOutputTiming(" + PictureSequences.TIMING_DEFAULT + ")");
            if (timingTakes) outputTiming = PictureSequences.TIMING_DEFAULT;
            return timingTakes;
        }
        @Override public int imaxType() { log.add("getImaxType()"); return imaxType; }
        @Override public int userTiming() throws Exception {
            log.add("getOutputTimingInfo()");
            if (failReads) throw new Exception("57 failed");
            return timing;
        }
        @Override public int format3d() throws Exception {
            log.add("getCurrent3DFormat()");
            if (failReads) throw new Exception("24 failed");
            return format;
        }
        @Override public int aiContrast() { log.add("getAIContrastStatus(0)"); return ai; }
        @Override public boolean aiContrastSet(boolean on) {
            log.add("toggleAIContrast(0," + (on ? 1 : 0) + ")");
            if (takes) ai = on ? 1 : 0;
            return true;
        }
        @Override public int antiRbe() { log.add("getRainbowReductionStatus()"); return rbe; }
        /** The vendor's side effect of the anti rainbow switch (TITAN testers: the colour temperature back to standard). */
        Runnable onRbe;
        @Override public boolean antiRbeSet(boolean on) {
            log.add("setRainbowReductionStatus(" + (on ? 1 : 0) + ")");
            if (takes) rbe = on ? 1 : 0;
            if (onRbe != null) onRbe.run();
            return true;
        }
        /** DisplayManager 204 / 206: the rainbow reduction mode (TITAN), any other value refused as Gmpf does. */
        int rbeMode = RBE_STANDARD;
        @Override public int antiRbeMode() { log.add("getRainbowReductionLevel()"); return rbeMode; }
        @Override public boolean antiRbeModeSet(int mode) {
            if (mode != RBE_STANDARD && mode != RBE_ENHANCED) throw new IllegalArgumentException("setRainbowReductionLevel " + mode);
            log.add("setRainbowReductionLevel(" + mode + ")");
            if (takes) rbeMode = mode;
            return true;
        }
        @Override public int gamut(int source, int pictureMode) {
            if (source < SOURCE_NONE || source > SOURCE_MAX) throw new IllegalArgumentException("source " + source);
            if (pictureMode < PICTURE_MODE_MIN || pictureMode > PICTURE_MODE_MAX) throw new IllegalArgumentException("mode " + pictureMode);
            log.add("getDispColorSpace(" + source + "," + pictureMode + ")");
            return gamut;
        }
        @Override public int gamutSet(int value) {
            if (value != GAMUT_NATIVE && value != GAMUT_BT2020 && value != GAMUT_P3 && value != GAMUT_BT709 && value != GAMUT_ADOBE) {
                outOfRange++;
                throw new IllegalArgumentException("switchDispColorSpace " + value);
            }
            log.add("switchDispColorSpace(" + value + ")");
            if (takes) gamut = value;
            return 0;
        }
        @Override public int aisr() { log.add("getAisrType()"); return aisr; }
        @Override public boolean aisrSet(boolean on) {
            log.add("setAisrType(" + (on ? 1 : 0) + ")");
            if (takes) aisr = on ? 1 : 0;
            return true;
        }
        @Override public int pictureMode() { log.add("getPictureMode(0)"); return mode; }
    }

    /** A vendor with the screen displacement: the picture moves {@code room} steps each way, then reads its edge. */
    static final class FakeHead implements PanTiltHal {
        final List<String> log = HalTrace.list();
        /** every head command of the fake's life (log is cleared between steps) */
        final List<String> every = new ArrayList<>();
        int room = 1;
        boolean ak = true;
        final int[] pos = new int[5];
        /** the next this many stop commands fail like a dead binder (logged as "fail(cmd)") */
        int failStops;

        @Override public int translate(int direction, boolean onlyCheck) {
            if (direction < UP || direction > RIGHT) throw new IllegalArgumentException("translationKst " + direction);
            log.add("translationKst(" + direction + "," + onlyCheck + ")");
            if (pos[direction] >= room) return AT_EDGE;
            if (!onlyCheck) pos[direction]++;
            return CAN_MOVE;
        }
        @Override public boolean headMove(int cmd) {
            if (cmd < HEAD_LEFT || cmd > HEAD_STOP_TILT) throw new IllegalArgumentException("pantiltElectricMove " + cmd);
            if ((cmd == HEAD_STOP_PAN || cmd == HEAD_STOP_TILT) && failStops > 0) {
                failStops--;
                log.add("fail(" + cmd + ")");
                throw new IllegalStateException("DeadObjectException");
            }
            log.add("pantiltElectricMove(" + cmd + ",0.0)");
            every.add(cmd + "");
            return true;
        }
        @Override public boolean moveAk() { log.add("getAccTriggerAK()"); return ak; }
        @Override public boolean moveAkTriggerSet(boolean on) { log.add("temporarySwitchTrigger(2," + on + ")"); return true; }
        @Override public boolean kstPrepare(boolean enter, int type) {
            if (type != Hal.PREPARE_SHIFT) throw new IllegalArgumentException("setKstPrepare type " + type);
            log.add("setKstPrepare(" + enter + "," + type + ")");
            return true;
        }
    }

    public static void main(String[] a) throws Exception {
        memc();
        gamut();
        switches();
        head();
        headMixedArrows();
        headFailedStop();
        repeatGate();
        CHECK.done();
    }

    static void memc() throws Exception {
        ok("memc tokens = the stock levels off, weak, medium, strong, original frame", String.join(",", PictureSequences.MEMC_TOKENS).equals("off,low,medium,high,original"));
        for (int l = 0; l <= 4; l++) {
            ok("memc token round trip " + l, PictureSequences.memcLevel(PictureSequences.memcToken(l)) == l);
        }
        ok("memc 5 and -1 have no token, 4 is the original frame", PictureSequences.memcToken(5) == null && PictureSequences.memcToken(-1) == null
                && "original".equals(PictureSequences.memcToken(4)));
        ok("memc unknown token = -1", PictureSequences.memcLevel("original_frame") == -1 && PictureSequences.memcLevel(null) == -1);
        FakePicture p = new FakePicture();
        p.memc = 2;
        ok("memc read: 161 first, then 32", PictureSequences.memcRead(p) == 2 && p.log.equals(List.of("getFDBoostStatus(0)", "getMemcLevel(0)")));
        p.log.clear();
        p.fd = 1;
        ok("memc read under the FD boost: the original frame, 32 not read", PictureSequences.memcRead(p) == PictureSequences.MEMC_ORIGINAL
                && p.log.equals(List.of("getFDBoostStatus(0)")));
        p.fd = 0;
        p.memc = 4;
        ok("memc read 4 from 32: no level", PictureSequences.memcRead(p) == -1);
        p.memc = 0;
        p.log.clear();
        ok("memc set 3 = toggleFDBoost(0,0), setMemcLevel(0,3), then the stock read", PictureSequences.memcSet(p, 3) == 3
                && p.log.equals(List.of("toggleFDBoost(0,0)", "setMemcLevel(0,3)", "getFDBoostStatus(0)", "getMemcLevel(0)")));
        p.takes = false;
        ok("memc set the vendor keeps: the old level read back", PictureSequences.memcSet(p, 1) == 3);
        p.takes = true;
        for (int bad : new int[] {4, -1, 5}) {
            p.log.clear();
            boolean thrown = false;
            try {
                PictureSequences.memcSet(p, bad);
            } catch (IllegalArgumentException e) {
                thrown = true;
            }
            ok("memc set " + bad + " refused before the HAL, nothing sent", thrown && p.log.isEmpty() && p.outOfRange == 0);
        }
    }

    static void gamut() throws Exception {
        ok("gamut tokens in the stock list order", String.join(",", PictureSequences.GAMUT_TOKENS).equals("native,bt2020,adobe,p3,bt709"));
        ok("gamut values: native 4, BT.2020 1, Adobe 7, DCI-P3 2, BT.709 3", java.util.Arrays.equals(PictureSequences.GAMUT_VALUES,
                new int[] {4, 1, 7, 2, 3}));
        for (int i = 0; i < PictureSequences.GAMUT_TOKENS.length; i++) {
            String t = PictureSequences.GAMUT_TOKENS[i];
            int v = PictureSequences.GAMUT_VALUES[i];
            ok("gamut round trip " + t, PictureSequences.value(PictureSequences.GAMUT_TOKENS, PictureSequences.GAMUT_VALUES, t) == v
                    && t.equals(PictureSequences.token(PictureSequences.GAMUT_TOKENS, PictureSequences.GAMUT_VALUES, v)));
        }
        ok("gamut 0, 5, 6 have no token", PictureSequences.token(PictureSequences.GAMUT_TOKENS, PictureSequences.GAMUT_VALUES, 0) == null
                && PictureSequences.token(PictureSequences.GAMUT_TOKENS, PictureSequences.GAMUT_VALUES, 5) == null
                && PictureSequences.token(PictureSequences.GAMUT_TOKENS, PictureSequences.GAMUT_VALUES, 6) == null);
        ok("gamut source: the HDMI port 1..3, else 0", PictureSequences.gamutSource(1) == 1 && PictureSequences.gamutSource(3) == 3
                && PictureSequences.gamutSource(-1) == 0 && PictureSequences.gamutSource(0) == 0 && PictureSequences.gamutSource(4) == 0);
        FakePicture p = new FakePicture();
        p.mode = 29;
        p.gamut = PictureHal.GAMUT_P3;
        ok("gamut read: 34, then 103(port, mode)", PictureSequences.gamutRead(p, 2) == 2
                && p.log.equals(List.of("getPictureMode(0)", "getDispColorSpace(2,29)")));
        for (int mode : new int[] {0, 41}) {
            p.log.clear();
            p.mode = mode;
            ok("gamut read in stock mode " + mode + ": 103 sent", PictureSequences.gamutRead(p, -1) == 2
                    && p.log.equals(List.of("getPictureMode(0)", "getDispColorSpace(0," + mode + ")")));
        }
        for (int mode : new int[] {-1, 42, 255}) {
            p.log.clear();
            p.mode = mode;
            ok("gamut read when 34 reads " + mode + " (no stock mode): -1, 103 not sent", PictureSequences.gamutRead(p, 1) == -1
                    && p.log.equals(List.of("getPictureMode(0)")));
        }
        p.mode = 10;
        p.log.clear();
        ok("gamut set Adobe = switchDispColorSpace(7), then the stock read", PictureSequences.gamutSet(p, 7, -1) == 7
                && p.log.equals(List.of("switchDispColorSpace(7)", "getPictureMode(0)", "getDispColorSpace(0,10)")));
        for (int bad : new int[] {0, 5, 6, 8, -1}) {
            p.log.clear();
            boolean thrown = false;
            try {
                PictureSequences.gamutSet(p, bad, 1);
            } catch (IllegalArgumentException e) {
                thrown = true;
            }
            ok("gamut set " + bad + " refused before the HAL, nothing sent", thrown && p.log.isEmpty() && p.outOfRange == 0);
        }
        ok("gamut refused in the office mode 25 only", !PictureSequences.gamutAllowed(25) && PictureSequences.gamutAllowed(10)
                && PictureSequences.gamutAllowed(40) && PictureSequences.gamutAllowed(29));
    }

    static void switches() throws Exception {
        FakePicture p = new FakePicture();
        ok("AI contrast on = toggleAIContrast(0,1), read back on", PictureSequences.aiContrastSet(p, true)
                && p.log.equals(List.of("toggleAIContrast(0,1)", "getAIContrastStatus(0)")));
        p.log.clear();
        ok("AI contrast off = toggleAIContrast(0,0), read back off", !PictureSequences.aiContrastSet(p, false)
                && p.log.equals(List.of("toggleAIContrast(0,0)", "getAIContrastStatus(0)")));
        p.takes = false;
        ok("AI contrast the vendor keeps off: reads off", !PictureSequences.aiContrastSet(p, true));
        p.ai = 2;
        ok("AI contrast reads on only for 1", !PictureSequences.aiContrastSet(p, true));
        p.takes = true;
        p.log.clear();
        ok("rainbow reduction on = 205(1), read 203", PictureSequences.antiRbeSet(p, true)
                && p.log.equals(List.of("setRainbowReductionStatus(1)", "getRainbowReductionStatus()")));
        p.takes = false;
        ok("rainbow reduction the vendor keeps on: reads on", PictureSequences.antiRbeSet(p, false));
        p.rbe = 2;
        ok("rainbow reduction reads on only for 1", !PictureSequences.antiRbeSet(p, true));
        p.takes = true;
        p.log.clear();
        ok("super resolution on = 120(1), read 121", PictureSequences.superResSet(p, true)
                && p.log.equals(List.of("setAisrType(1)", "getAisrType()")));
        p.takes = false;
        ok("super resolution the vendor keeps on: reads on", PictureSequences.superResSet(p, false));
        p.aisr = 2;
        ok("super resolution: any read but 0 and -1 is on (stock PictureFactory)", PictureSequences.superResSet(p, false)
                && PictureSequences.superResOn(3) && PictureSequences.superResOn(1));
        p.aisr = -1;
        ok("super resolution: a -1 read is off", !PictureSequences.superResSet(p, true)
                && !PictureSequences.superResOn(0) && !PictureSequences.superResOn(-1));
    }

    static void head() throws Exception {
        ok("keys: up 1, down 2, left 3 (and numpad 4), right 4 (and numpad 6), others 0", PanTiltMove.direction(19) == 1
                && PanTiltMove.direction(20) == 2 && PanTiltMove.direction(21) == 3 && PanTiltMove.direction(149) == 3
                && PanTiltMove.direction(22) == 4 && PanTiltMove.direction(153) == 4 && PanTiltMove.direction(23) == 0
                && PanTiltMove.direction(4) == 0);
        PanTiltMove both = new PanTiltMove(new FakeHead(), true);
        ok("head commands: up 6, down 7, left 3, right 4", both.headCommand(1) == 6 && both.headCommand(2) == 7
                && both.headCommand(3) == 3 && both.headCommand(4) == 4 && both.headCommand(0) == 0);
        PanTiltMove tiltOnly = new PanTiltMove(new FakeHead(), false);
        ok("a head without pan: no left / right command", tiltOnly.headCommand(3) == 0 && tiltOnly.headCommand(4) == 0
                && tiltOnly.headCommand(1) == 6 && tiltOnly.headCommand(2) == 7);
        ok("stops: 8 after up / down, 5 after left / right", PanTiltMove.stopCommand(1) == 8 && PanTiltMove.stopCommand(2) == 8
                && PanTiltMove.stopCommand(3) == 5 && PanTiltMove.stopCommand(4) == 5);
        FakeHead h = new FakeHead();
        PanTiltMove m = new PanTiltMove(h, true);
        m.open();
        ok("open with the move keystone on: read 7, pause it 15(2,false)", h.log.equals(List.of("getAccTriggerAK()", "temporarySwitchTrigger(2,false)")));
        h.log.clear();
        ok("first UP press: setKstPrepare(true, 1) first (stock OnlyDisplacementView), then the picture shifts one step",
                m.down(19) == PanTiltStep.SHIFTED && !m.headMoving()
                && h.log.equals(List.of("setKstPrepare(true,1)", "translationKst(1,true)", "translationKst(1,false)",
                        "temporarySwitchTrigger(2,false)")));
        h.log.clear();
        ok("UP at the edge: the head turns up (6), the keystone resumes first", m.down(19) == PanTiltStep.HEAD && m.headMoving()
                && h.log.equals(List.of("translationKst(1,true)", "translationKst(1,true)", "temporarySwitchTrigger(2,true)",
                "pantiltElectricMove(6,0.0)")));
        h.log.clear();
        ok("a repeat while the head turns: no second head command", m.down(19) == PanTiltStep.EDGE
                && h.log.equals(List.of("translationKst(1,true)")));
        h.log.clear();
        ok("the UP key released: stop 8", m.up(19) && !m.headMoving() && h.log.equals(List.of("pantiltElectricMove(8,0.0)")));
        h.log.clear();
        ok("every DPAD key UP stops, also without a head move (stock)", m.up(21) && h.log.equals(List.of("pantiltElectricMove(5,0.0)")));
        h.log.clear();
        ok("another key: nothing sent", m.down(23) == PanTiltStep.NONE && !m.up(23) && h.log.isEmpty());
        h.pos[3] = 1;
        h.log.clear();
        ok("LEFT at the edge: the head turns left (3)", m.down(21) == PanTiltStep.HEAD && h.log.contains("pantiltElectricMove(3,0.0)"));
        h.log.clear();
        m.stopHead();
        ok("the watchdog stop: both stops, pan 5 then tilt 8", h.log.equals(List.of("pantiltElectricMove(5,0.0)",
                "pantiltElectricMove(8,0.0)")) && !m.headMoving());
        h.log.clear();
        m.stopHead();
        ok("a stop while idle still sends both (stock sends stops on every UP)", h.log.equals(List.of("pantiltElectricMove(5,0.0)",
                "pantiltElectricMove(8,0.0)")));
        h.pos[4] = 1;
        m.down(22);
        h.log.clear();
        m.close();
        ok("close while the head turns: stops 5 and 8, the keystone resumes, then setKstPrepare(false, 1)",
                h.log.equals(List.of("pantiltElectricMove(5,0.0)", "pantiltElectricMove(8,0.0)", "temporarySwitchTrigger(2,true)",
                        "setKstPrepare(false,1)")));
        h.log.clear();
        m.close();
        ok("a second close: the stops only, the keystone is not resumed twice", h.log.equals(List.of("pantiltElectricMove(5,0.0)",
                "pantiltElectricMove(8,0.0)")));
        FakeHead off = new FakeHead();
        off.ak = false;
        PanTiltMove n = new PanTiltMove(off, false);
        n.open();
        off.pos[1] = 1;
        off.pos[3] = 1;
        n.down(19);
        n.up(19);
        n.down(21);
        n.close();
        ok("without the move keystone: never paused or resumed", off.log.stream().noneMatch(x -> x.startsWith("temporarySwitchTrigger")));
        ok("setKstPrepare(true, 1) once at the first key, (false, 1) once at the close",
                off.log.stream().filter(x -> x.equals("setKstPrepare(true,1)")).count() == 1
                && off.log.get(off.log.size() - 1).equals("setKstPrepare(false,1)")
                && off.log.indexOf("setKstPrepare(true,1)") < off.log.indexOf("translationKst(1,true)"));
        FakeHead idle = new FakeHead();
        PanTiltMove o = new PanTiltMove(idle, true);
        o.open();
        o.down(23);
        o.close();
        ok("a page closed without an arrow: no setKstPrepare at all", idle.log.stream().noneMatch(x -> x.startsWith("setKstPrepare")));
        ok("a head without pan never turns left", off.log.stream().noneMatch(x -> x.equals("pantiltElectricMove(3,0.0)")));
        ok("the head commands sent: up 6, stop 8, stop 5, left 3, stops, stops, right 4, stops, stops",
                String.join(" ", h.every).equals("6 8 5 3 5 8 5 8 4 5 8 5 8"));
    }

    /** review P3-1: RIGHT held turns the head, UP tapped on top must not leave the pan turning with the flag down. */
    static void headMixedArrows() throws Exception {
        FakeHead h = new FakeHead();
        PanTiltMove m = new PanTiltMove(h, true);
        m.open();
        h.pos[4] = 1;
        h.pos[1] = 1;
        ok("RIGHT held at the edge: the head pans (4)", m.down(22) == PanTiltStep.HEAD && m.headMoving());
        h.log.clear();
        ok("UP tapped while it pans: no tilt command", m.down(19) == PanTiltStep.EDGE && !h.log.contains("pantiltElectricMove(6,0.0)"));
        h.log.clear();
        ok("UP released: its stop 8 (stock), then the pan stop 5, the flag drops after them", m.up(19) && !m.headMoving()
                && h.log.equals(List.of("pantiltElectricMove(8,0.0)", "pantiltElectricMove(5,0.0)")));
        h.log.clear();
        ok("RIGHT released after: its stop 5 once", m.up(22) && h.log.equals(List.of("pantiltElectricMove(5,0.0)")));
        m.down(22);
        h.log.clear();
        ok("RIGHT released while it pans: one stop 5, no second equal stop", m.up(22) && h.log.equals(List.of("pantiltElectricMove(5,0.0)")));
        m.down(19);
        h.log.clear();
        ok("UP held turns the tilt (6), LEFT released on top: its stop 5, then the tilt stop 8", m.headMoving() && m.up(21)
                && h.log.equals(List.of("pantiltElectricMove(5,0.0)", "pantiltElectricMove(8,0.0)")) && !m.headMoving());
        m.down(22);
        m.down(19);
        m.up(19);
        h.log.clear();
        m.close();
        ok("RIGHT held, UP tapped, close: the pan stop 5 goes out again with 8, the keystone resumes, setKstPrepare(false, 1)",
                h.log.equals(List.of("pantiltElectricMove(5,0.0)", "pantiltElectricMove(8,0.0)", "temporarySwitchTrigger(2,true)",
                        "setKstPrepare(false,1)")));
    }

    /** review P3-2: a stop that throws keeps the flag up, so the watchdog, the focus loss or the close try again. */
    static void headFailedStop() throws Exception {
        FakeHead h = new FakeHead();
        PanTiltMove m = new PanTiltMove(h, true);
        m.open();
        h.pos[4] = 1;
        h.pos[1] = 1;
        m.down(22);
        h.failStops = 1;
        h.log.clear();
        ok("the stop of the released key fails: the call throws", throwsOn(() -> m.up(22)));
        ok("a failed stop keeps the flag up and may be tried again", m.headMoving() && h.log.equals(List.of("fail(5)")) && m.retryStop());
        h.log.clear();
        m.stopHead();
        ok("the watchdog try: both stops go out, the flag drops, no more tries", !m.headMoving()
                && h.log.equals(List.of("pantiltElectricMove(5,0.0)", "pantiltElectricMove(8,0.0)")) && !m.retryStop());
        m.down(22);
        m.down(19);
        h.failStops = 1;
        h.log.clear();
        ok("UP released over a turning pan, its stop 8 fails: the pan stop 5 still goes out", throwsOn(() -> m.up(19))
                && h.log.equals(List.of("fail(8)", "pantiltElectricMove(5,0.0)")) && m.headMoving());
        h.failStops = 1;
        h.log.clear();
        ok("the watchdog stop with the pan stop failing: the tilt stop still goes out, the flag stays up", throwsOn(m::stopHead)
                && h.log.equals(List.of("fail(5)", "pantiltElectricMove(8,0.0)")) && m.headMoving());
        int tries = 0;
        while (tries < 100 && m.retryStop()) tries++;
        ok("the watchdog retries a failing stop " + PanTiltMove.STOP_RETRIES + " times in a row, then stops trying",
                tries == PanTiltMove.STOP_RETRIES && PanTiltMove.STOP_RETRIES == 5 && !m.retryStop());
        h.failStops = 1;
        h.log.clear();
        ok("close with a failing stop: the other stop, the keystone resume and setKstPrepare(false, 1) still go out",
                throwsOn(m::close) && h.log.equals(List.of("fail(5)", "pantiltElectricMove(8,0.0)", "temporarySwitchTrigger(2,true)",
                        "setKstPrepare(false,1)")));
        m.stopHead();
        m.open();
        m.down(22);
        h.failStops = 1;
        ok("a new head turn may be retried again", throwsOn(() -> m.up(22)) && m.retryStop());
    }

    interface Step { void run() throws Exception; }

    static boolean throwsOn(Step s) {
        try {
            s.run();
            return false;
        } catch (Exception e) {
            return true;
        }
    }

    /** review P3-3: at most one repeat waits for the HAL thread, so the UP's stop never queues behind a backlog. */
    static void repeatGate() {
        RepeatGate g = new RepeatGate();
        ok("a first DOWN is posted", g.offer(0) && g.waiting() == 1);
        ok("a repeat while a press waits is dropped", !g.offer(1) && !g.offer(2) && g.waiting() == 1);
        g.taken();
        ok("the press started: the next repeat is posted, one at a time", g.offer(3) && !g.offer(4) && g.waiting() == 1);
        ok("a first DOWN of another key is always posted, also while a repeat waits", g.offer(0) && g.waiting() == 2);
        g.taken();
        ok("a repeat while any press waits is dropped", !g.offer(5) && g.waiting() == 1);
        g.taken();
        ok("all presses ran: nothing waits, a repeat is posted again", g.waiting() == 0 && g.offer(6));
        g.taken();
        int posted = 0;
        for (int r = 1; r <= 40; r++) if (g.offer(r)) posted++;
        ok("40 repeats while the HAL is stuck: one posted", posted == 1 && g.waiting() == 1);
    }
}
