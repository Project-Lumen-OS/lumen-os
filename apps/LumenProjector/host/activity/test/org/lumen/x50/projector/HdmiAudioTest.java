// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.audio.ChipTable;
import org.lumen.audio.MediaPath;
import org.lumen.hdmi.EdidModes;
import org.lumen.projector.cec.EarcRules;
import org.lumen.projector.cec.EarcStep;
import org.lumen.testkit.Check;
import org.lumen.testkit.HalTrace;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * x50-hdmi host checks (devices/g0111/stock analysis): the HDMI sequences with a fake HAL, the sound-output
 * and HDMI rules (the HB rules with the X50 stock values), and static checks of the Android glue (AudioOutput,
 * AudioPath, HdmiSource, MenuActivity, the manifest, the strings of every locale).
 *   java org.lumen.x50.projector.HdmiAudioTest APP_DIR
 */
public final class HdmiAudioTest {
    // lumen-testkit (apps/core/lumen-testkit): the counter, the summary line, exit 1 on a failure or when nothing ran
    private static final Check CHECK = new Check("HdmiAudioTest");

    static void ok(String what, boolean c) {
        CHECK.ok(what, c);
    }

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
        sequences();
        gameSpeed();
        rules();
        optical(new File(a[0]));
        statics(new File(a[0]));
        CHECK.done();
    }

    /**
     * The optical jack is model data: the chip table of each model whose stock audio.ini has spdif_jack_type 1 maps SPDIF
     * to path 1, the RS30 tables do not; a switch to it reaches the vendor as stock threadInit sends it (AUDIO 2: 100 at the
     * switch start, then 1, AUDIO 3 read back), through the one X50 vendor output (HalOutput).
     */
    static void optical(File host) throws Exception {
        File g = new File(System.getProperty("lumen.gsi"));
        for (String m : new String[] {"h0061", "h0062", "h0063", "g0111", "g0100"}) {
            ChipTable t = ChipTable.parse(new String(java.nio.file.Files.readAllBytes(new File(g, "devices/" + m + "/audio/chip_volume.tsv").toPath()),
                    java.nio.charset.StandardCharsets.UTF_8));
            ok(m + ": SPDIF is the optical path 1 (stock spdif_jack_type 1)", t.pathOf(AudioRules.TYPE_LINE_DIGITAL) == MediaPath.OPTICAL);
        }
        for (String m : new String[] {"vendors/xgimi/lines/rs30/audio/chip_volume.tsv"}) {
            ChipTable t = ChipTable.parse(new String(java.nio.file.Files.readAllBytes(new File(g, m).toPath()), java.nio.charset.StandardCharsets.UTF_8));
            ok(m + ": no optical path (stock G0115 spdif_jack_type 0)", t.pathOf(AudioRules.TYPE_LINE_DIGITAL) == MediaPath.NONE);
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
        ok("HDMI mode Enhanced -> Compatible = 4, 39, 40(0), 39", HdmiSequences.edidFlip(f) == 0
                && f.log.equals(List.of("4", "39", "40(0)", "39")));
        f.log.clear();
        ok("HDMI mode Compatible -> Enhanced = 40(1)", HdmiSequences.edidFlip(f) == 1 && f.log.contains("40(1)"));
        f.log.clear();
        f.edid = 2;
        ok("the value 2 of Lumen beta 7 Enhanced shows Compatible (stock getHdmiVersion) and steps to Enhanced 1",
                HdmiSequences.edidFlip(f) == 1 && f.log.contains("40(1)"));
        f.log.clear();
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
                HdmiSequences.edidFlip(g);
            } catch (HdmiSequences.NoHdmi e) {
                refused = true;
            }
            ok("EDID refused without HDMI on screen (TV 4 = " + s + "), nothing sent", refused && g.log.equals(List.of("4")));
            g.log.clear();
            refused = false;
            try {
                HdmiSequences.edidSet(g, EdidModes.COMPATIBLE);
            } catch (HdmiSequences.NoHdmi e) {
                refused = true;
            }
            ok("HDMI mode set refused without HDMI on screen (TV 4 = " + s + "), nothing sent", refused && g.log.equals(List.of("4")));
            g.log.clear();
            refused = false;
            try {
                HdmiSequences.rangeStep(g, 1);
            } catch (HdmiSequences.NoHdmi e) {
                refused = true;
            }
            ok("range refused without HDMI (" + s + ")", refused && g.log.equals(List.of("4")));
            g.log.clear();
            refused = false;
            try {
                HdmiSequences.gameModeSet(g, AudioRules.GAME_ON);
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
        ok("range auto -> full = 63(1), read 64", HdmiSequences.rangeStep(f, 1) == 1 && f.log.equals(List.of("4", "64", "63(1)", "64")));
        ok("range full -> limited", HdmiSequences.rangeStep(f, 1) == 2);
        ok("range limited -> auto (wraps)", HdmiSequences.rangeStep(f, 1) == 0);
        ok("range auto <- limited (left)", HdmiSequences.rangeStep(f, -1) == 2);
        f = new Fake();
        f.prop = new int[] {1, 0, 1};
        ok("game off = 147(0), 146(1), then 77 + 148", HdmiSequences.gameModeSet(f, AudioRules.GAME_OFF) == AudioRules.GAME_OFF
                && f.log.equals(List.of("4", "147(0)", "146(1)", "77", "148")));
        f.log.clear();
        ok("game on = 77, 76(the option again), 147(0), 146(0), 77, 148", HdmiSequences.gameModeSet(f, AudioRules.GAME_ON) == AudioRules.GAME_ON
                && f.log.equals(List.of("4", "77", "76(1)", "147(0)", "146(0)", "77", "148")));
        f.log.clear();
        ok("game auto = 147(1) only", HdmiSequences.gameModeSet(f, AudioRules.GAME_AUTO) == AudioRules.GAME_AUTO
                && f.log.equals(List.of("4", "147(1)", "77", "148")));
        f.log.clear();
        f.option = 9;
        HdmiSequences.gameModeSet(f, AudioRules.GAME_ON);
        ok("game on with an option outside 0..3: 76 not sent", !f.log.contains("76(9)"));
        f = new Fake();
        f.okSet = false;
        boolean threw = false;
        try {
            HdmiSequences.gameModeSet(f, AudioRules.GAME_OFF);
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
        // t16 (t15 live BUG A: every press sent 129(1), the row read Off): the stock "switch when" choice, only in Auto,
        // and a step sends the OTHER value (stock setGameEnhanceTiming(type) = 129(type == 0))
        f = new Fake();
        f.prop = new int[] {1, 1, 1};
        f.allm = true;
        ok("ALLM step in Auto from 'on ALLM signal' = 4, 77, 148, 130, 129(false), 130", !HdmiSequences.allmStep(f)
                && f.log.equals(List.of("4", "77", "148", "130", "129(false)", "130")));
        f.log.clear();
        ok("ALLM step in Auto from 'on a game console' sends 129(true): the stock default (1:1:1:1) can be restored",
                HdmiSequences.allmStep(f) && f.log.equals(List.of("4", "77", "148", "130", "129(true)", "130")));
        for (int[] p : new int[][] {{1, 0, 1}, {0, 0, 1}, {1, 1, 2}}) {
            Fake g = new Fake();
            g.prop = p;
            boolean refused = false;
            try {
                HdmiSequences.allmStep(g);
            } catch (HdmiSequences.NotAuto e) {
                refused = true;
            }
            ok("ALLM step refused unless the game mode reads Auto (148 " + Arrays.toString(p) + "), nothing sent",
                    refused && g.log.equals(List.of("4", "77", "148")));
        }
        Fake nh = new Fake();
        nh.source = 0;
        nh.prop = new int[] {1, 1, 1};
        boolean noHdmi = false;
        try {
            HdmiSequences.allmStep(nh);
        } catch (HdmiSequences.NoHdmi e) {
            noHdmi = true;
        }
        ok("ALLM step refused without HDMI on screen, nothing sent", noHdmi && nh.log.equals(List.of("4")));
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
        ok("speed keys: 0 / 1 standard, 2 / 3 top speed, else unavailable", "speed_standard".equals(Menu.speedKey(0))
                && "speed_standard".equals(Menu.speedKey(1)) && "speed_top".equals(Menu.speedKey(2)) && "speed_top".equals(Menu.speedKey(3))
                && "unavailable".equals(Menu.speedKey(-1)) && "unavailable".equals(Menu.speedKey(4)));
    }

    static void rules() {
        // AOSP AudioDeviceInfo types
        ok("AOSP device type values", AudioRules.TYPE_BUILTIN_SPEAKER == 2 && AudioRules.TYPE_WIRED_HEADSET == 3
                && AudioRules.TYPE_WIRED_HEADPHONES == 4 && AudioRules.TYPE_BLUETOOTH_A2DP == 8 && AudioRules.TYPE_HDMI_ARC == 10
                && AudioRules.TYPE_USB_DEVICE == 11 && AudioRules.TYPE_LINE_DIGITAL == 6 && AudioRules.TYPE_USB_HEADSET == 22
                && AudioRules.TYPE_HDMI_EARC == 29);
        ok("SPDIF is AudioDeviceInfo.TYPE_LINE_DIGITAL (6, 14 is TYPE_FM), stock path 1", AudioRules.TYPE_LINE_DIGITAL == 6
                && AudioRules.isStockPath(1) && HdmiHal.PATH_SPDIF == 1 && MediaPath.OPTICAL == 1);
        for (int p : new int[] {0, 1, 2, 3, 4, 6, 100}) ok("stock path " + p, AudioRules.isStockPath(p));
        for (int p : new int[] {5, 7, 8, 9, -1, 99}) ok("not a stock path " + p, !AudioRules.isStockPath(p));
        // rows
        List<String> k = AudioRules.kinds(Arrays.asList("ARC", "BT"), true, "AUTO");
        ok("rows: Auto, Speaker, ARC, BT", k.equals(List.of("AUTO", "SPEAKER", "ARC", "BT")));
        ok("rows: soundbar known without ARC now (System Audio gap)",
                AudioRules.kinds(new ArrayList<>(), true, "AUTO").equals(List.of("AUTO", "SPEAKER", "ARC")));
        ok("rows: the stored choice always listed", AudioRules.kinds(new ArrayList<>(), false, "USB").equals(List.of("AUTO", "SPEAKER", "USB")));
        ok("rows: never SPDIF as a connected kind", !AudioRules.kinds(Arrays.asList("SPDIF", "ARC"), false, "AUTO").contains("SPDIF"));
        ok("rows: no optical row without the jack", !AudioRules.kinds(Arrays.asList("ARC"), true, "AUTO", false).contains("OPTICAL")
                && !AudioRules.kinds(Arrays.asList("ARC"), true, "AUTO").contains("OPTICAL"));
        ok("rows: the optical jack right after Speaker, always (stock voice_audio_spdif)",
                AudioRules.kinds(Arrays.asList("ARC", "BT"), true, "AUTO", true).equals(List.of("AUTO", "SPEAKER", "OPTICAL", "ARC", "BT"))
                && AudioRules.kinds(new ArrayList<>(), false, "AUTO", true).equals(List.of("AUTO", "SPEAKER", "OPTICAL"))
                && AudioRules.kinds(new ArrayList<>(), false, "OPTICAL", true).equals(List.of("AUTO", "SPEAKER", "OPTICAL")));
        ok("format row: the optical jack chosen", AudioRules.formatRowVisible(false, false, "OPTICAL")
                && !AudioRules.formatRowVisible(false, false, "SPEAKER"));
        ok("kind of types: no SPDIF / bus / speaker", AudioRules.kindOf(AudioRules.TYPE_LINE_DIGITAL) == null && AudioRules.kindOf(21) == null
                && AudioRules.kindOf(2) == null && "ARC".equals(AudioRules.kindOf(29)) && "BT".equals(AudioRules.kindOf(8)));
        ok("step through rows wraps", "SPEAKER".equals(AudioRules.step(k, "AUTO", 1)) && "BT".equals(AudioRules.step(k, "AUTO", -1))
                && "AUTO".equals(AudioRules.step(k, "BT", 1)) && "SPEAKER".equals(AudioRules.step(k, "gone", 1)));
        ok("format row: ARC now, or the soundbar chosen and known", AudioRules.formatRowVisible(true, false, "AUTO")
                && AudioRules.formatRowVisible(false, true, "ARC") && !AudioRules.formatRowVisible(false, true, "AUTO")
                && !AudioRules.formatRowVisible(false, false, "ARC"));
        ok("formats in stock order PCM, Passthrough, Auto", Arrays.equals(AudioRules.FORMATS, new String[] {"pcm", "bypass", "auto"}));
        ok("never chosen = PCM (stock MtkAudio.init)", "pcm".equals(AudioRules.FORMAT_DEFAULT));
        ok("format step", "bypass".equals(AudioRules.formatStep("pcm", 1)) && "auto".equals(AudioRules.formatStep("pcm", -1))
                && "pcm".equals(AudioRules.formatStep("auto", 1)));
        ok("format parameter", "digital_output_format=bypass".equals(AudioRules.formatParameter("bypass")));
        boolean bad = false;
        try {
            AudioRules.formatParameter("dts");
        } catch (IllegalArgumentException e) {
            bad = true;
        }
        ok("unknown format refused", bad);
        // CEC
        ok("System Audio: soundbar / auto on, speaker and others unchanged (stock)", AudioRules.systemAudioFor("SPEAKER") == null
                && Boolean.TRUE.equals(AudioRules.systemAudioFor("ARC")) && Boolean.TRUE.equals(AudioRules.systemAudioFor("AUTO"))
                && AudioRules.systemAudioFor("BT") == null);
        ok("System Audio change only with CEC, control, an AVR and a different mode",
                AudioRules.systemAudioChange(false, true, true, true, true) && !AudioRules.systemAudioChange(false, false, true, true, true)
                && !AudioRules.systemAudioChange(false, true, false, true, true) && !AudioRules.systemAudioChange(false, true, true, false, true)
                && !AudioRules.systemAudioChange(false, true, true, true, false));
        ok("CEC volume: local outputs off, soundbar follows the control switch", Boolean.FALSE.equals(AudioRules.cecVolumeFor("SPEAKER", true))
                && Boolean.FALSE.equals(AudioRules.cecVolumeFor("BT", true)) && Boolean.TRUE.equals(AudioRules.cecVolumeFor("ARC", true))
                && AudioRules.cecVolumeFor("AUTO", null) == null);
        // eARC (EarcLink, the Z9X / HB EarcRules.step)
        ok("eARC linked, no ARC output: connect", EarcRules.step(3, false, false) == EarcStep.CONNECT
                && EarcRules.step(3, true, false) == EarcStep.CONNECT);
        ok("eARC linked, ARC listed: nothing", EarcRules.step(3, false, true) == EarcStep.NONE
                && EarcRules.step(3, true, true) == EarcStep.NONE);
        ok("link ended: remove ours only", EarcRules.step(1, true, true) == EarcStep.DISCONNECT
                && EarcRules.step(0, false, true) == EarcStep.NONE && EarcRules.step(-1, false, false) == EarcStep.NONE);
        // HDMI
        ok("ports 1..3 are sources 1..3, others none", AudioRules.sourceOfPort(1) == 1 && AudioRules.sourceOfPort(3) == 3
                && AudioRules.sourceOfPort(0) < 0 && AudioRules.sourceOfPort(4) < 0 && AudioRules.sourceOfPort(200004) < 0);
        ok("pick: the latest opened port while shown, else the first, none = -1", AudioRules.pickPort(new int[] {1, 3}, 3) == 3
                && AudioRules.pickPort(new int[] {1, 3}, 2) == 1 && AudioRules.pickPort(new int[0], 2) == -1
                && AudioRules.pickPort(null, 2) == -1);
        ok("HDMI mode shown: 1 = Enhanced, every other read Compatible (stock getHdmiVersion after gmuiapi's + 1)",
                HdmiHal.EDID.row(1) == EdidModes.ENHANCED && HdmiHal.EDID.row(0) == EdidModes.COMPATIBLE
                && HdmiHal.EDID.row(2) == EdidModes.COMPATIBLE && HdmiHal.EDID.row(3) == EdidModes.COMPATIBLE
                && HdmiHal.EDID.row(-1) == EdidModes.COMPATIBLE);
        ok("HDMI mode values 0 / 1 (SignalEnum 1 / 2 minus gmuiapi's 1, edid_2_version_val=1; live 2026-11-15: 0 loads"
                + " edid14_2.bin, 1 edid20_non_hrr_2.bin)", HdmiHal.EDID.wire(EdidModes.COMPATIBLE) == 0
                && HdmiHal.EDID.wire(EdidModes.ENHANCED) == 1);
        ok("game mode of 148: {1,0,o} off, {0,0,o} on, {x,1,o} auto", AudioRules.gameModeOf(new int[] {1, 0, 1}, 1) == 0
                && AudioRules.gameModeOf(new int[] {0, 0, 1}, 1) == 1 && AudioRules.gameModeOf(new int[] {0, 1, 1}, 1) == 2);
        ok("game mode of a reply that does not fit = -1", AudioRules.gameModeOf(null, 1) == -1
                && AudioRules.gameModeOf(new int[] {0, 0, 2}, 1) == -1 && AudioRules.gameModeOf(new int[] {2, 0, 1}, 1) == -1
                && AudioRules.gameModeOf(new int[] {0, 0}, 0) == -1);
        // t16: the ALLM row as stock newsettings (game_enhance_mode page): only in Auto, two choices
        ok("ALLM row shown in Auto only", AudioRules.allmShown(AudioRules.GAME_AUTO) && !AudioRules.allmShown(AudioRules.GAME_OFF)
                && !AudioRules.allmShown(AudioRules.GAME_ON) && !AudioRules.allmShown(-1) && !AudioRules.allmShown(3));
        ok("game speed row shown in On only (stock PictureFactory, isGameMode4)", AudioRules.speedShown(AudioRules.GAME_ON)
                && !AudioRules.speedShown(AudioRules.GAME_OFF) && !AudioRules.speedShown(AudioRules.GAME_AUTO)
                && !AudioRules.speedShown(-1) && !AudioRules.speedShown(3));
        ok("ALLM values: 130 true = on ALLM signal, false = on a game console", "allm_signal".equals(Menu.allmKey(true))
                && "allm_device".equals(Menu.allmKey(false)));
        ok("ALLM row is a choice (OK / LEFT / RIGHT step it), not a switch", MenuRow.ALLM.kind == RowKind.CHOICE
                && Menu.act(MenuRow.ALLM, MenuKey.OK) == MenuAct.NEXT && Menu.act(MenuRow.ALLM, MenuKey.LEFT) == MenuAct.PREV
                && Menu.act(MenuRow.ALLM, MenuKey.RIGHT) == MenuAct.NEXT);
        ok("game step off -> on -> auto -> off; unknown -> on", AudioRules.gameStep(0, 1) == 1 && AudioRules.gameStep(1, 1) == 2
                && AudioRules.gameStep(2, 1) == 0 && AudioRules.gameStep(-1, 1) == 1 && AudioRules.gameStep(0, -1) == 2);
        ok("menu token of the optical choice", "optical".equals(X50MenuTokens.outputToken("OPTICAL"))
                && "OPTICAL".equals(X50MenuTokens.outputKind("optical")) && "out_optical".equals(Menu.outKey("OPTICAL", false)));
        ok("menu text keys", "out_earc".equals(Menu.outKey("ARC", true)) && "out_arc".equals(Menu.outKey("ARC", false))
                && "out_auto".equals(Menu.outKey(null, false)) && "fmt_bypass".equals(Menu.formatKey("bypass"))
                && "edid_20".equals(Menu.edidKey(1)) && "edid_14".equals(Menu.edidKey(0)) && "edid_14".equals(Menu.edidKey(2)) && "range_limited".equals(Menu.rangeKey(2))
                && "game_auto".equals(Menu.gameKey(2)) && "unavailable".equals(Menu.gameKey(-1)));
    }

    static String read(File f) throws Exception {
        return Check.read(f);
    }

    /** The text without comment lines (javadoc lines start with '*', line comments with '//'). */
    static String code(String s) {
        StringBuilder b = new StringBuilder();
        for (String line : s.split("\n")) {
            String t = line.trim();
            if (t.startsWith("*") || t.startsWith("/*") || t.startsWith("//")) continue;
            b.append(line).append('\n');
        }
        return b.toString();
    }

    static int count(String s, String sub) {
        return Check.count(s, sub);
    }

    static void statics(File app) throws Exception {
        File src = new File(app, "src/org/lumen/x50/projector");
        String gmpf = gmpfView(src);
        for (String g : new String[] {
                "if (source < HdmiHal.SOURCE_MEDIA || source > HdmiHal.SOURCE_HDMI3) {",
                "if (!AudioRules.isStockPath(path)) {",
                "if (!HdmiHal.EDID.writable(v)) {",
                "if (r < HdmiHal.RANGE_AUTO || r > HdmiHal.RANGE_LIMITED) {",
                "if (option < 0 || option > HdmiHal.GAME_OPTION_MAX) {",
                "if (type != HdmiHal.GAME_TYPE_MANUAL && type != HdmiHal.GAME_TYPE_AUTO) {"}) {
            ok("Gmpf value guard: " + g, count(gmpf, g) == 1);
        }
        ok("TV 3 range checked before sending", gmpf.indexOf("is not a stock X50 source (0..3)") < gmpf.indexOf("call(Call.SWITCH_INPUT_SOURCE"));
        ok("AUDIO 2 path checked before sending", gmpf.indexOf("is not a stock path (0, 2, 3, 4, 6, 100)") < gmpf.indexOf("call(Call.SET_AUDIO_OUTPUT"));
        ok("TV 40 checked before sending", gmpf.indexOf("is not a stock HDMI mode value (0, 1)") < gmpf.indexOf("call(Call.SET_EDID_VERSION"));
        ok("146 sends 0 on / 1 off only", gmpf.contains("call(Call.SET_GAME_MODE_STATE, p -> p.writeInt(on ? 0 : 1)")
                && count(gmpf, "Call.SET_GAME_MODE_STATE") == 1);
        ok("game mode per source (GmTv 61 / 62) not sent, HGiG (TV 191) only as the game menu's one Call",
                !gmpf.contains("setGameModeOptionForSource") && count(gmpf, "Call.SET_HGIG_MODE") == 1);
        // core-menu-x50game: VRR (TV 145) only as the game menu's one Call, sent through GameSequences (test/GameTest)
        ok("VRR only through the game menu's one call site", count(gmpf, "Call.SET_VRR_MODE_ENABLE,") == 1);
        ok("CEC frames, ARC switch and audio device switch mode never sent (framework / stock audio server own them)",
                !gmpf.contains("sendCecTxMsg") && !gmpf.contains("setARCEnable") && !gmpf.contains("setCecEnable")
                && !gmpf.contains("setAudioDeviceSwitchMode") && !gmpf.contains("switchInputSourceWithCallingPid"));
        String path = read(new File(src, "AudioPath.java"));
        ok("AudioPath: only the vendor adapter of lumen-audio PathSwitch (AUDIO 2 / 3, no own switch or level)",
                path.contains("PathSwitch.install(ctx, VENDOR)") && path.contains("call.run(new HalOutput(g))")
                && !path.contains("g.audioOutput(") && !path.contains("setParameters") && !path.contains("HalSink"));
        String halOut = read(new File(src, "HalOutput.java"));
        ok("HalOutput: AUDIO 2 / 3 only, one call each", halOut.contains("g.audioOutput(path)") && halOut.contains("return g.audioOutputRead();")
                && count(halOut, "g.audioOutput(") == 1 && !halOut.contains("setParameters"));
        String out = read(new File(src, "AudioOutput.java"));
        ok("AudioOutput: SPDIF off at the process start and at boot completed", out.contains("sH.post(() -> spdifOff(\"process start\"));")
                && out.contains("h.post(() -> spdifOff(\"boot completed\"));"));
        ok("AudioOutput: SPDIF non-default for media", out.contains("setDeviceAsNonDefaultForStrategy(media,")
                && out.contains("AudioDeviceInfo.TYPE_LINE_DIGITAL, \"\")"));
        ok("AudioOutput: the preferred device is the AOSP API, no force use", out.contains("am.setPreferredDeviceForStrategy(media, want)")
                && !code(out).contains("setForceUse("));
        ok("AudioOutput: format from the stored choice or PCM", out.contains("return AudioRules.isFormat(f) ? f : AudioRules.FORMAT_DEFAULT;")
                && out.contains("am.setParameters(AudioRules.formatParameter(f))"));
        ok("AudioOutput: no HAL", !out.contains("Gmpf") && !out.contains("HalThread"));
        ok("no X50 HdmiVolume copy (lumen-audio StockVolume)", !new File(src, "HdmiVolume.java").exists());
        String hs = read(new File(src, "HdmiSource.java"));
        ok("HdmiSource: TV 3 only through send, TV 4 only through read4", count(hs, "g.switchInputSource(") == 1
                && count(hs, "g.currentInputSource()") == 1);
        ok("HdmiSource: unknown ports send nothing", hs.contains("if (ports == null) return;                      // unknown: nothing decided"));
        ok("HdmiSource: the self-heal never switches to HDMI", hs.contains("send(g, HdmiHal.SOURCE_MEDIA, \"self-heal on \""));
        ok("HdmiSource: tvinput's provider", hs.contains("AUTHORITY = \"org.lumen.tvinput.hdmistate\"")
                && hs.contains("call(URI, \"hdmi_state\", null, null)"));
        // the core cec/EarcLink (LumenProjector.core), its MT9681 seam the adapter's Family and HalThread
        String earc = read(new File(app.getParentFile(), "LumenProjector/core/src/org/lumen/projector/cec/EarcLink.java"));
        String fam = read(new File(app, "src/org/lumen/projector/Family.java"));
        String halt = read(new File(src, "HalThread.java"));
        ok("EarcLink: TV 79 only, never TV 65 by itself", earc.contains("Family.earcStatus(s -> h.post(() -> onStatus(s, \"read, \" + why)));")
                && fam.contains("org.lumen.x50.projector.HalThread.earcStatus(status);") && halt.contains("int s = g.earcStatus();")
                && !earc.contains("earcSet(") && !fam.contains("earcSet(") && !code(fam).contains("setArcMode")
                && !code(earc).contains("setArcMode") && !code(earc).contains("java.lang.reflect")
                && !code(fam).contains("java.lang.reflect") && !fam.contains("arcModeOn"));
        ok("EarcLink: the plain ARC output, as stock seteARCStatus", earc.contains("AudioDeviceInfo.TYPE_HDMI_ARC, \"\");")
                && earc.contains("am.setWiredDeviceConnectionState(arc, on ? 1 : 0);"));
        ok("EarcLink: only our own output removed", earc.contains("EarcStep step = EarcRules.step(status, sOurs, present, interactive());")
                && earc.contains("step = EarcRules.afterLinkEnd(step, systemAudioOn());"));
        ok("menu: the eARC row starts a link watch", read(new File(src, "MenuActivity.java")).contains("EarcLink.userChanged(on);"));
        String appj = read(new File(src, "App.java"));
        ok("App installs the four modules after the X50 check", appj.indexOf("if (!isX50()) {") < appj.indexOf("AudioOutput.install(this);")
                && appj.contains("AudioPath.install(this);") && !appj.contains("HdmiVolume") && appj.contains("HdmiSource.install(this);")
                && appj.contains("EarcLink.install(this);"));
        ok("SCREEN_ON re-checks the path and CEC", appj.contains("AudioPath.onScreenOn();") && appj.contains("AudioOutput.onScreenOn();"));
        String boot = read(new File(src, "BootReceiver.java"));
        ok("boot completed reaches AudioOutput and AudioPath", boot.contains("AudioOutput.onBootCompleted(c);")
                && boot.contains("AudioPath.onBootCompleted(c);") && boot.indexOf("!App.isX50()") < boot.indexOf("AudioPath.onBootCompleted"));
        String menu = read(new File(src, "MenuActivity.java"));
        ok("menu: HDMI rows through HdmiSequences only", menu.contains("HdmiSequences.edidFlip(hdmi)") && menu.contains("HdmiSequences.rangeStep(hdmi, d)")
                && menu.contains("HdmiSequences.gameModeSet(hdmi,") && !menu.contains("hdmi.edidVersionSet(") && !menu.contains("hdmi.hdmiRangeSet(")
                && !menu.contains("hdmi.gameStateSet(") && !menu.contains("hdmi.switchInputSource(") && !menu.contains("hdmi.audioOutput("));
        ok("menu: \"HDMI only\" note instead of a failure", menu.contains("if (e instanceof HdmiSequences.NoHdmi) {"));
        // t16: the ALLM row steps through HdmiSequences.allmStep only (never a blind 129 from the menu), starts hidden and
        // follows the game mode (read on open, after every game mode step); NotAuto / NoHdmi hide it
        ok("menu: ALLM through HdmiSequences.allmStep", menu.contains("case ALLM: bg(r, () -> show(r, str(Menu.allmKey(HdmiSequences.allmStep(hdmi)))));")
                && !menu.contains("hdmi.allmSet(") && !menu.contains("!hdmi.allm()") && !menu.contains("HdmiSequences.allmSet("));
        // t19: top speed only from the stock confirm dialog's CONFIRM, with the corner reset; standard without a dialog;
        // the menu never sends 76 itself
        int gs = menu.indexOf("case GAME_SPEED: bg(r, () -> {");
        int gd = menu.indexOf("dialog(R.string.speed_top, R.string.speed_top_confirm, R.string.speed_switch,", gs);
        int gc = menu.indexOf("if (ans == ConfirmAnswer.CONFIRM) bg(r, () -> show(r, str(Menu.speedKey(", gd);
        int gt = menu.indexOf("HdmiSequences.gameSpeedTop(hdmi, () -> Sequences.cornerReset(hal))", gc);
        ok("menu: top speed only after the confirm dialog's CONFIRM, with Sequences.cornerReset", gs > 0 && gd > gs && gc > gd
                && gt > gc && count(menu, "HdmiSequences.gameSpeedTop(") == 1);
        int gb = menu.indexOf("HdmiSequences.gameSpeedBasic(hdmi)", gs);
        ok("menu: standard from top speed without a dialog, before it", gb > gs && gb < gd && count(menu, "HdmiSequences.gameSpeedBasic(") == 1);
        ok("menu: no 76 from the menu itself", !menu.contains("hdmi.gameOptionSet("));
        String allow = read(new File(app.getAbsoluteFile().getParentFile().getParentFile(), "devices/g0111/research/allowed_lumenprojector.tsv"));
        ok("allow list: 76 names the game speed values and 38 the reset after top speed",
                allow.contains("t19 game speed row: 2 -> 1 / 3 -> 0 (setGameModeOptionHrrNormal), 1 -> 2 / 0 -> 3 after the confirm dialog")
                        && allow.contains("t19 also right after 76 to top speed: PictureViewModel.switchGameModeSpeed setIChipReset"));
        ok("menu: game speed read on open and HDMI-only when no HDMI input",
                menu.contains("show(MenuRow.GAME_SPEED, str(Menu.speedKey(HdmiSequences.gameSpeedRead(hdmi))));")
                        && menu.contains("fail(MenuRow.GAME_SPEED, e);"));
        ok("menu: ALLM and game speed rows hidden until the game mode reads Auto / On",
                menu.contains("        if (r == MenuRow.ALLM || r == MenuRow.GAME_SPEED) l.setVisibility(View.GONE);\n"));
        ok("menu: game speed row follows the game mode read and every game mode step", menu.contains("            speedFor(level);\n")
                && menu.contains("                        speedFor(now);\n") && menu.contains("        boolean shown = AudioRules.speedShown(level);\n")
                && menu.contains("if (!AudioRules.speedShown(HdmiSequences.gameModeRead(hdmi))) {"));
        ok("menu: ALLM row follows the game mode read and every game mode step", menu.contains("            allmFor(level);\n")
                && menu.contains("                        allmFor(now);\n") && menu.contains("        boolean shown = AudioRules.allmShown(level);\n"));
        ok("menu: NotAuto and NoHdmi hide the ALLM row", menu.contains("        if (e instanceof HdmiSequences.NotAuto) {\n")
                && menu.contains("            if (r == MenuRow.ALLM || r == MenuRow.GAME_MODE) allmShown(false);\n"));
        ok("menu: tvinput settings link (the old X50 MenuActivity, now a redirect to the shared HdmiPage)", menu.contains("\"org.lumen.tvinput.SettingsActivity\""));
        String mf = read(new File(app, "AndroidManifest.xml"));
        for (String p : new String[] {"android.permission.MODIFY_AUDIO_ROUTING", "android.permission.MODIFY_AUDIO_SETTINGS",
                "android.permission.QUERY_AUDIO_STATE", "android.permission.HDMI_CEC", "org.lumen.tvinput.permission.HDMI_STATE"}) {
            ok("manifest uses " + p, mf.contains("<uses-permission android:name=\"" + p + "\" />"));
        }
        // strings: every new key in the default and the 17 locale folders
        String[] keys = {"section_hdmi", "row_sound_output", "row_audio_format", "row_hdmi_version", "row_hdmi_range", "row_game_mode",
                "row_allm", "row_hdmi_inputs", "out_auto", "out_speaker", "out_arc", "out_earc", "out_bt", "out_wired", "out_usb",
                "fmt_pcm", "fmt_bypass", "fmt_auto", "edid_14", "edid_20", "range_auto", "range_full", "range_limited", "game_off",
                "game_on", "game_auto", "hdmi_only", "allm_signal", "allm_device"};
        File[] dirs = new File(app, "res").listFiles((d, n) -> n.startsWith("values"));
        ok("18 string folders", dirs != null && dirs.length == 18);
        // a text shared through lumen-common-strings is an alias in the default folder (its translations live in the
        // module; ProjectorTest checks that every alias resolves in every locale)
        String def = read(new File(app, "res/values/strings_hdmi.xml"));
        for (File d : dirs) {
            File f = new File(d, "strings_hdmi.xml");
            String x = f.exists() ? read(f) : "";
            for (String k : keys) ok(d.getName() + " has " + k, x.contains("<string name=\"" + k + "\">")
                    || java.util.regex.Pattern.compile("<string name=\"" + k + "\">@string/lumen_[a-z0-9_]+</string>").matcher(def).find());
        }
        ok("row_earc in the default folder", read(new File(app, "res/values/strings_hdmi.xml")).contains("name=\"row_earc\""));
        for (MenuRow r : new MenuRow[] {MenuRow.SOUND_OUTPUT, MenuRow.AUDIO_FORMAT, MenuRow.EARC, MenuRow.HDMI_VERSION,
                MenuRow.HDMI_RANGE, MenuRow.GAME_MODE, MenuRow.ALLM, MenuRow.HDMI_INPUTS}) {
            ok(r + " has a title string", read(new File(app, "res/values/strings_hdmi.xml")).contains("name=\"" + r.key() + "\""));
        }
        ok("HDMI rows in the HDMI section", MenuRow.HDMI_VERSION.section == MenuSection.HDMI
                && MenuRow.GAME_MODE.section == MenuSection.HDMI && MenuRow.SOUND_OUTPUT.section == MenuSection.SOUND);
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
}
