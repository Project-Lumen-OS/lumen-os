// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.audio.ChipTable;
import org.lumen.audio.MediaPath;
import org.lumen.hdmi.EdidModes;
import org.lumen.projector.cec.EarcRules;
import org.lumen.projector.cec.EarcStep;
import org.lumen.testkit.Check;
import org.lumen.testkit.HalTrace;
import org.lumen.projector.game.GameState;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * x50-hdmi host checks (stock analysis): the HDMI sequences with a fake HAL and the HDMI rules with the X50 stock values.
 *   java org.lumen.x50.projector.HdmiAudioTest
 */
public final class HdmiAudioTest {
    // lumen-testkit (apps/core/lumen-testkit): the counter, the summary line, exit 1 on a failure or when nothing ran
    private static final Check CHECK = new Check("HdmiAudioTest");

    static void ok(String what, boolean c) {
        CHECK.ok(what, c);
    }

    /** AudioDeviceInfo.TYPE_LINE_DIGITAL. */
    private static final int TYPE_LINE_DIGITAL = 6;

    static final class Fake implements HdmiHal {
        final List<String> log = HalTrace.list();
        int source = 2, edid = 1, range = 0, option = 1, status = 0, path = 0;
        boolean earc = true, allm = false, okSet = true;
        int[] prop = {1, 0, 1};

        @Override public boolean switchInputSource(int s) { log.add("3(" + s + ")"); source = s; return true; }
        @Override public int currentInputSource() { log.add("4"); return source; }
        @Override public void audioOutput(int p) { log.add("A2(" + p + ")"); path = p; }
        @Override public int audioOutputRead() { log.add("A3"); return path; }
        @Override public int edidVersion() { log.add("39"); return edid; }
        @Override public boolean edidVersionSet(int v) { log.add("40(" + v + ")"); edid = v; return true; }
        @Override public int hdmiRange() { log.add("64"); return range; }
        @Override public boolean hdmiRangeSet(int r) { log.add("63(" + r + ")"); range = r; return true; }
        @Override public boolean earc() { log.add("66"); return earc; }
        @Override public boolean earcSet(boolean on) { log.add("65(" + on + ")"); earc = on; return true; }
        @Override public int earcStatus() { log.add("79"); return status; }
        @Override public boolean allm() { log.add("130"); return allm; }
        @Override public boolean allmSet(boolean on) { log.add("129(" + on + ")"); allm = on; return true; }
        @Override public int gameOption() { log.add("77"); return option; }
        /** 76 also moves the option 148 reports (live X50 v1.3.38: GM_DISP_SCENE_V3 getGameModeProp Type/State/Opt). */
        @Override public boolean gameOptionSet(int o) { log.add("76(" + o + ")"); option = o; prop = new int[] {prop[0], prop[1], o}; return true; }
        /** The vendor's side effect of the game mode switch (TITAN testers: the HDR tone mapping dropped). */
        Runnable onGameState;
        @Override public boolean gameStateSet(boolean on) {
            log.add("146(" + (on ? 0 : 1) + ")");
            if (onGameState != null) onGameState.run();
            prop = new int[] {on ? 0 : 1, prop[1], option};
            return okSet;
        }
        @Override public boolean gameTypeSet(int t) {
            log.add("147(" + t + ")");
            prop = new int[] {prop[0], t, option};
            return okSet;
        }
        @Override public int[] gameProp() { log.add("148"); return prop.clone(); }
        int aspect = HdmiHal.ASPECT_AUTO;
        @Override public int aspect() { log.add("36"); return aspect; }
        @Override public boolean aspectSet(int v) {
            if (v != ASPECT_4_3 && v != ASPECT_16_9 && v != ASPECT_AUTO && v != ASPECT_ORIGINAL) throw new IllegalArgumentException("35 " + v);
            log.add("35(" + v + ")");
            aspect = v;
            return true;
        }
    }

    public static void main(String[] a) throws Exception {
        FamilyModels.tables();
        sequences();
        gameSpeed();
        rules();
        optical();
        CHECK.done();
    }

    /**
     * The optical jack is model data: the chip table of each model whose stock audio.ini has spdif_jack_type 1 maps SPDIF
     * to path 1, the RS30 tables do not; a switch to it reaches the vendor as stock threadInit sends it (AUDIO 2: 100 at the
     * switch start, then 1, AUDIO 3 read back), through the one X50 vendor output (HalOutput).
     */
    static void optical() throws Exception {
        File g = new File(System.getProperty("lumen.gsi"));
        for (String m : new String[] {"h0061", "h0062", "h0063", "g0111", "g0100"}) {
            ChipTable t = ChipTable.parse(new String(java.nio.file.Files.readAllBytes(new File(g, "devices/" + m + "/audio/chip_volume.tsv").toPath()),
                    java.nio.charset.StandardCharsets.UTF_8));
            ok(m + ": SPDIF is the optical path 1 (stock spdif_jack_type 1)", t.pathOf(TYPE_LINE_DIGITAL) == MediaPath.OPTICAL);
        }
        for (String m : new String[] {"vendors/xgimi/lines/rs30/audio/chip_volume.tsv"}) {
            ChipTable t = ChipTable.parse(new String(java.nio.file.Files.readAllBytes(new File(g, m).toPath()), java.nio.charset.StandardCharsets.UTF_8));
            ok(m + ": no optical path (stock G0115 spdif_jack_type 0)", t.pathOf(TYPE_LINE_DIGITAL) == MediaPath.NONE);
        }
        ok("heard: the optical route alone is path 1, the attached SPDIF never beats the speaker",
                MediaPath.heard(List.of(MediaPath.OPTICAL)) == 1 && MediaPath.heard(List.of(MediaPath.OPTICAL, MediaPath.SPEAKER)) == 0
                && MediaPath.heard(List.of(MediaPath.OPTICAL, MediaPath.ARC)) == MediaPath.ARC);
        Fake f = new Fake();
        HalOutput out = new HalOutput(f);
        out.select(MediaPath.SWITCHING);
        out.select(MediaPath.OPTICAL);
        ok("optical: AUDIO 2(100), 2(1), 3 as stock setXgimiPathForDeviceDelay + threadInit", out.read() == 1
                && f.log.equals(List.of("A2(100)", "A2(1)", "A3")));
        f.log.clear();
        out.select(MediaPath.SWITCHING);
        out.select(MediaPath.SPEAKER);
        ok("back to the speaker: AUDIO 2(100), 2(0)", out.read() == 0 && f.log.equals(List.of("A2(100)", "A2(0)", "A3")));
    }

    static void sequences() throws Exception {
        Fake f = new Fake();                    // TV 39 reads 1: the stock default edid_mode 1:1:1:1 = Enhanced
        ok("Enhanced on Enhanced: read only (4, 39, 39)", HdmiSequences.edidSet(f, EdidModes.ENHANCED) == 1
                && f.log.equals(List.of("4", "39", "39")));
        f.log.clear();
        ok("Compatible = 40(0)", HdmiSequences.edidSet(f, EdidModes.COMPATIBLE) == 0 && f.log.equals(List.of("4", "39", "40(0)", "39")));
        f.log.clear();
        f.edid = 2;
        ok("Compatible over the beta 7 value 2 (shown Compatible) writes 0", HdmiSequences.edidSet(f, EdidModes.COMPATIBLE) == 0
                && f.log.contains("40(0)"));
        f.log.clear();
        f.edid = 3;
        ok("Enhanced over 3 (2.1, no X50 row) writes 1", HdmiSequences.edidSet(f, EdidModes.ENHANCED) == 1 && f.log.contains("40(1)"));
        for (int s : new int[] {0, -1, 4, 34}) {
            Fake g = new Fake();
            g.source = s;
            boolean refused = false;
            try {
                HdmiSequences.edidSet(g, EdidModes.COMPATIBLE);
            } catch (HdmiSequences.NoHdmi e) {
                refused = true;
            }
            ok("HDMI mode set refused without HDMI on screen (TV 4 = " + s + "), nothing sent", refused && g.log.equals(List.of("4")));
            g.log.clear();
            refused = false;
            try {
                HdmiSequences.gameModeSet(g, GameState.ON);
            } catch (HdmiSequences.NoHdmi e) {
                refused = true;
            }
            ok("game mode refused without HDMI (" + s + ")", refused && g.log.equals(List.of("4")));
        }
        for (int s = 1; s <= 3; s++) {
            Fake g = new Fake();
            g.source = s;
            ok("HDMI " + s + " counts as HDMI", HdmiSequences.needHdmi(g) == s);
        }
        f = new Fake();
        f.prop = new int[] {1, 0, 1};
        ok("game off = 147(0), 146(1), then 77 + 148", HdmiSequences.gameModeSet(f, GameState.OFF) == GameState.OFF
                && f.log.equals(List.of("4", "147(0)", "146(1)", "77", "148")));
        f.log.clear();
        ok("game on = 77, 76(the option again), 147(0), 146(0), 77, 148", HdmiSequences.gameModeSet(f, GameState.ON) == GameState.ON
                && f.log.equals(List.of("4", "77", "76(1)", "147(0)", "146(0)", "77", "148")));
        f.log.clear();
        ok("game auto = 147(1) only", HdmiSequences.gameModeSet(f, GameState.AUTO) == GameState.AUTO
                && f.log.equals(List.of("4", "147(1)", "77", "148")));
        f.log.clear();
        f.option = 9;
        HdmiSequences.gameModeSet(f, GameState.ON);
        ok("game on with an option outside 0..3: 76 not sent", !f.log.contains("76(9)"));
        f = new Fake();
        f.okSet = false;
        boolean threw = false;
        try {
            HdmiSequences.gameModeSet(f, GameState.OFF);
        } catch (IllegalStateException e) {
            threw = true;
        }
        ok("147 / 146 false is a failure", threw);
        for (int bad : new int[] {-1, 3, 7}) {
            Fake g = new Fake();
            boolean r = false;
            try {
                HdmiSequences.gameModeSet(g, bad);
            } catch (IllegalArgumentException e) {
                r = true;
            }
            ok("game level " + bad + " refused before any call", r && g.log.isEmpty());
        }
        f = new Fake();
        ok("ALLM = 129, read back 130", HdmiSequences.allmSet(f, true) && f.log.equals(List.of("129(true)", "130")));
        f = new Fake();
        f.log.clear();
        ok("eARC = 65, read back 66", !HdmiSequences.earcSet(f, false) && f.log.equals(List.of("65(false)", "66")));
    }

    /** t19: the game speed row, stock PictureViewModel.setGameModeOptionHrrNormal / switchGameModeSpeed. */
    static void gameSpeed() throws Exception {
        ok("options: 0 basic, 1 basic + HFR, 2 top speed + HFR, 3 top speed", HdmiHal.GAME_OPTION_BASIC == 0
                && HdmiHal.GAME_OPTION_BASIC_HFR == 1 && HdmiHal.GAME_OPTION_TOP_HFR == 2 && HdmiHal.GAME_OPTION_TOP == 3);
        ok("top speed = 2 or 3 only", !HdmiSequences.topSpeed(0) && !HdmiSequences.topSpeed(1) && HdmiSequences.topSpeed(2)
                && HdmiSequences.topSpeed(3) && !HdmiSequences.topSpeed(4) && !HdmiSequences.topSpeed(-1));
        ok("basic keeps the high frame rate half: 2 -> 1, 3 -> 0", HdmiSequences.basicOption(2) == 1 && HdmiSequences.basicOption(3) == 0);
        ok("top speed keeps the high frame rate half: 1 -> 2, 0 -> 3", HdmiSequences.topOption(1) == 2 && HdmiSequences.topOption(0) == 3);
        final List<String> resets = new ArrayList<>();
        HdmiSequences.CornerReset k = () -> { resets.add("reset"); return true; };
        for (int[] c : new int[][] {{0, 3}, {1, 2}}) {
            Fake f = new Fake();
            f.option = c[0];
            resets.clear();
            ok("top speed from " + c[0] + " = 4, 77, 76(" + c[1] + "), corner reset, 4, 77",
                    HdmiSequences.gameSpeedTop(f, () -> { f.log.add("reset"); return true; }) == c[1]
                            && f.log.equals(List.of("4", "77", "76(" + c[1] + ")", "reset", "4", "77")));
        }
        for (int[] c : new int[][] {{3, 0}, {2, 1}}) {
            Fake f = new Fake();
            f.option = c[0];
            ok("standard from " + c[0] + " = 4, 77, 76(" + c[1] + "), 4, 77, no keystone call",
                    HdmiSequences.gameSpeedBasic(f) == c[1] && f.log.equals(List.of("4", "77", "76(" + c[1] + ")", "4", "77")));
        }
        for (int o : new int[] {2, 3}) {
            Fake f = new Fake();
            f.option = o;
            resets.clear();
            ok("top speed when 77 already reads " + o + ": nothing sent, no reset",
                    HdmiSequences.gameSpeedTop(f, k) == o && f.log.equals(List.of("4", "77")) && resets.isEmpty());
        }
        for (int o : new int[] {0, 1}) {
            Fake f = new Fake();
            f.option = o;
            ok("standard when 77 already reads " + o + ": nothing sent (stock \"no need to switch\")",
                    HdmiSequences.gameSpeedBasic(f) == o && f.log.equals(List.of("4", "77")));
        }
        Fake bad = new Fake();
        bad.option = 7;
        resets.clear();
        ok("an option outside 0..3 reads -1 and nothing is sent", HdmiSequences.gameSpeedRead(bad) == -1
                && HdmiSequences.gameSpeedTop(bad, k) == -1 && HdmiSequences.gameSpeedBasic(bad) == -1 && resets.isEmpty()
                && !String.join(",", bad.log).contains("76("));
        Fake media = new Fake();
        media.source = HdmiHal.SOURCE_MEDIA;
        boolean threw = false;
        try {
            HdmiSequences.gameSpeedTop(media, k);
        } catch (HdmiSequences.NoHdmi e) {
            threw = true;
        }
        ok("game speed without HDMI on screen: NoHdmi, only 4 sent", threw && media.log.equals(List.of("4")) && resets.isEmpty());
    }

    static void rules() {
        for (int p : new int[] {0, 1, 2, 3, 4, 6, 100}) ok("stock path " + p, HdmiRules.isStockPath(p));
        for (int p : new int[] {5, 7, 8, 9, -1, 99}) ok("not a stock path " + p, !HdmiRules.isStockPath(p));
        // eARC (EarcLink, the Z9X / HB EarcRules.step)
        ok("eARC linked, no ARC output: connect", EarcRules.step(3, false, false) == EarcStep.CONNECT
                && EarcRules.step(3, true, false) == EarcStep.CONNECT);
        ok("eARC linked, ARC listed: nothing", EarcRules.step(3, false, true) == EarcStep.NONE
                && EarcRules.step(3, true, true) == EarcStep.NONE);
        ok("link ended: remove ours only", EarcRules.step(1, true, true) == EarcStep.DISCONNECT
                && EarcRules.step(0, false, true) == EarcStep.NONE && EarcRules.step(-1, false, false) == EarcStep.NONE);
        // HDMI
        ok("ports 1..3 are sources 1..3, others none", HdmiRules.sourceOfPort(1) == 1 && HdmiRules.sourceOfPort(3) == 3
                && HdmiRules.sourceOfPort(0) < 0 && HdmiRules.sourceOfPort(4) < 0 && HdmiRules.sourceOfPort(200004) < 0);
        ok("HDMI mode shown: 1 = Enhanced, every other read Compatible (stock getHdmiVersion after gmuiapi's + 1)",
                HdmiHal.EDID.row(1) == EdidModes.ENHANCED && HdmiHal.EDID.row(0) == EdidModes.COMPATIBLE
                && HdmiHal.EDID.row(2) == EdidModes.COMPATIBLE && HdmiHal.EDID.row(3) == EdidModes.COMPATIBLE
                && HdmiHal.EDID.row(-1) == EdidModes.COMPATIBLE);
        ok("HDMI mode values 0 / 1 (SignalEnum 1 / 2 minus gmuiapi's 1, edid_2_version_val=1; live 2026-11-15: 0 loads"
                + " edid14_2.bin, 1 edid20_non_hrr_2.bin)", HdmiHal.EDID.wire(EdidModes.COMPATIBLE) == 0
                && HdmiHal.EDID.wire(EdidModes.ENHANCED) == 1);
        // t16: the ALLM row as stock newsettings (game_enhance_mode page): only in Auto, two choices
        ok("ALLM row shown in Auto only", HdmiRules.allmShown(GameState.AUTO) && !HdmiRules.allmShown(GameState.OFF)
                && !HdmiRules.allmShown(GameState.ON) && !HdmiRules.allmShown(-1) && !HdmiRules.allmShown(3));
        ok("game speed row shown in On only (stock PictureFactory, isGameMode4)", HdmiRules.speedShown(GameState.ON)
                && !HdmiRules.speedShown(GameState.OFF) && !HdmiRules.speedShown(GameState.AUTO)
                && !HdmiRules.speedShown(-1) && !HdmiRules.speedShown(3));
    }
}
