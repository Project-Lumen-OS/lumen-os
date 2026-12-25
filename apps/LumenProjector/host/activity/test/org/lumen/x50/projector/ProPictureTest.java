// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.testkit.Check;
import org.lumen.testkit.HalTrace;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Host checks of the X50 family's stock picture rows (rs30-parity-picture): the stock call sequences with their codes'
 * arguments (ProPictureSequences over ProPictureHal), the stock rules that refuse a row in a mode or for a content, and
 * the adapter rows on the RS30 and the X50 (Mt9681Features with X50ProPictureRows), with a recording fake held to the
 * argument ranges of the Gmpf Calls (devices/g0111/research/allowed_lumenprojector.tsv).
 *   java org.lumen.x50.projector.ProPictureTest
 */
public final class ProPictureTest {
    private static final Check CHECK = new Check("ProPictureTest");

    static void ok(String what, boolean v) { CHECK.ok(what, v); }

    /** A vendor with the family picture calls: the stock code of each call in its log line, ranges as the allow list. */
    static final class FakePro implements ProPictureHal {
        final List<String> log = HalTrace.list();
        int lightMode = 0, noise = 2, ucd = 0, hdrType = 0, imax = 0, gamma = 10, hdrMapping = 0, elderTone = 0, elderLevel = 1;
        boolean colorOpt;
        int outOfRange;

        private void range(boolean in, String what) {
            if (!in) { outOfRange++; throw new IllegalArgumentException(what); }
        }

        @Override public int lightMode() { log.add("5 getDlpLumensMode()"); return lightMode; }
        @Override public void lightModeSet(int mode) {
            range(mode == 0 || mode == 16 || mode == 17 || mode == 24, "setDlpLumensMode " + mode);
            log.add("4 setDlpLumensMode(" + mode + ")");
            lightMode = mode;
        }
        @Override public int noise() { log.add("30 get3DNR(0)"); return noise; }
        @Override public boolean noiseSet(int level) {
            range(level >= 0 && level <= 4, "set3DNR " + level);
            log.add("29 set3DNR(0," + level + ")");
            noise = level;
            return true;
        }
        @Override public int localContrast() { log.add("49 getUcdLevel(0)"); return ucd; }
        @Override public boolean localContrastSet(int level) {
            range(level >= 0 && level <= 3, "setUcdLevel " + level);
            log.add("45 setUcdLevel(0," + level + ")");
            ucd = level;
            return true;
        }
        @Override public int hdrType() { log.add("78 getHdrType()"); return hdrType; }
        @Override public int imaxContent() { log.add("163 getExtDecInfo(format&isimax)"); return imax; }
        @Override public int gamma() { log.add("116 getTvGammaLevel(0)"); return gamma; }
        @Override public boolean gammaSet(int level) {
            range(level >= 0 && level <= 8 || level >= 10 && level <= 12, "setTvGammaLevel " + level);
            log.add("115 setTvGammaLevel(0," + level + ")");
            gamma = level;
            return true;
        }
        @Override public boolean colorOpt() { log.add("112 getHsyPictureModeEnable(0)"); return colorOpt; }
        @Override public boolean colorOptSet(boolean on) {
            log.add("119 setHsyPictureModeEnable(0," + on + ")");
            colorOpt = on;
            return true;
        }
        @Override public int hdrMapping() { log.add("175 GetHDRDyToneMappingStatus(0)"); return hdrMapping; }
        /** The vendor's side effect of the tone mapping switch (settings_t_chain hdr_dy_tone -> ai_contrast_sw). */
        Runnable onHdrMapping;
        @Override public boolean hdrMappingSet(boolean on) {
            log.add("174 ToggleHDRDyToneMapping(0," + (on ? 1 : 0) + ")");
            hdrMapping = on ? 1 : 0;
            if (onHdrMapping != null) onHdrMapping.run();
            return true;
        }
        @Override public int elderTone() { log.add("179 getElderColorTone()"); return elderTone; }
        @Override public boolean elderToneSet(boolean on) {
            log.add("180 setElderColorTone(" + (on ? 1 : 0) + ")");
            elderTone = on ? 1 : 0;
            return true;
        }
        @Override public int elderLevel() { log.add("181 getElderColorLevel()"); return elderLevel; }
        @Override public boolean elderLevelSet(int level) {
            range(level >= 0 && level <= 2, "setElderColorLevel " + level);
            log.add("182 setElderColorLevel(" + level + ")");
            elderLevel = level;
            return true;
        }
        @Override public boolean pictureReset(int mode, int paramClass) {
            range(mode == 0 && (paramClass == 1 || paramClass == 2) || mode == -8 && paramClass == 0,
                    "ResetPictureToDefault " + mode + "," + paramClass);
            log.add("164 ResetPictureToDefault(0," + mode + "," + paramClass + ")");
            return true;
        }

        /** The writes only (the calls that change something), in order. */
        List<String> writes() {
            List<String> w = new ArrayList<>();
            for (String l : log) {
                String m = l.substring(l.indexOf(' ') + 1);
                if (m.startsWith("set") || m.startsWith("Toggle") || m.startsWith("Reset")) w.add(l);
            }
            return w;
        }
    }

    public static void main(String[] a) throws Exception {
        FamilyModels.tables();
        colorTemp();
        gamma();
        levelsAndSwitches();
        elder();
        resets();
        adapter();
        CHECK.done();
    }

    static void colorTemp() throws Exception {
        ModelMenu max = ModelMenu.of("G0155"), ultra = ModelMenu.of("G0170");
        FakePro p = new FakePro();
        ok("colour temperature reads the light-source mode", "standard".equals(ProPictureSequences.colorTempRead(p, max))
                && p.log.equals(Arrays.asList("5 getDlpLumensMode()")));
        p.log.clear();
        ok("movie: 4 setDlpLumensMode(16) between two reads", "movie".equals(ProPictureSequences.colorTempSet(p, "movie", max))
                && p.log.equals(Arrays.asList("5 getDlpLumensMode()", "4 setDlpLumensMode(16)", "5 getDlpLumensMode()")));
        p.log.clear();
        ok("the same mode again sends nothing (choiceLedMode)", "movie".equals(ProPictureSequences.colorTempSet(p, "movie", max))
                && p.writes().isEmpty());
        ok("D65 24, balanced 17", "d65".equals(ProPictureSequences.colorTempSet(p, "d65", max)) && p.lightMode == 24
                && "balanced".equals(ProPictureSequences.colorTempSet(p, "balanced", max)) && p.lightMode == 17);
        ok("G0168 (athena35pro, the G0170 build) names 17 balanced as the G0155 tree, not warm as the G0170 tree",
                ModelMenu.of("G0168").colorTemp("balanced") && !ModelMenu.of("G0168").colorTemp("warm") && ultra.colorTemp("warm")
                && Arrays.equals(ModelMenu.of("G0168").pictureModes(), ModelMenu.of("G0170").pictureModes())
                && ModelMenu.of("G0168").threeD.equals(ModelMenu.of("G0170").threeD) && !ModelMenu.of("G0168").originalFrame()
                && ModelMenu.of("G0168").gamut("adobe") && ultra.gamut("adobe"));
        ok("the RS30 Ultra names the same vendor mode 17 warm (image_mode_4_color_temp_athena3)",
                "warm".equals(ProPictureSequences.colorTempRead(p, ultra)) && "balanced".equals(ProPictureSequences.colorTempRead(p, max)));
        p.lightMode = 0;
        ok("RS30 Ultra: warm sends 17", "warm".equals(ProPictureSequences.colorTempSet(p, "warm", ultra)) && p.lightMode == 17);
        p.lightMode = 21;
        ok("a mode outside the row (performance light 21) reads as none", ProPictureSequences.colorTempRead(p, max) == null
                && ProPictureSequences.colorTempRead(p, ultra) == null);
        ok("office modes 6 and 25 refuse it, the RS30 bright mode 40 does not", !ProPictureSequences.colorTempAllowed(6)
                && !ProPictureSequences.colorTempAllowed(25) && ProPictureSequences.colorTempAllowed(40)
                && ProPictureSequences.colorTempAllowed(10));
        p.outOfRange = 0;
        int before = p.writes().size();
        for (String[] c : new String[][]{{"warm", "G0155"}, {"balanced", "G0170"}, {"warm", "G0168"}, {"cool", "G0155"}}) {
            boolean threw = false;
            try { ProPictureSequences.colorTempSet(p, c[0], ModelMenu.of(c[1])); } catch (IllegalArgumentException e) { threw = true; }
            ok(c[1] + ": " + c[0] + " is not its own token, it throws before any call", threw && p.outOfRange == 0
                    && p.writes().size() == before);
        }
    }

    static void gamma() throws Exception {
        ok("gamma curves by content: SDR BT.1886, HLG, other HDR ST 2084, each with manual",
                ProPictureSequences.gammaOptions(0).equals(Arrays.asList("bt1886", "manual"))
                && ProPictureSequences.gammaOptions(4).equals(Arrays.asList("hlg", "manual"))
                && ProPictureSequences.gammaOptions(1).equals(Arrays.asList("st2084", "manual"))
                && ProPictureSequences.gammaOptions(2).equals(Arrays.asList("st2084", "manual"))
                && ProPictureSequences.gammaOptions(5).equals(Arrays.asList("st2084", "manual"))
                && ProPictureSequences.gammaOptions(6).equals(Arrays.asList("st2084", "manual"))
                && ProPictureSequences.gammaOptions(-1).equals(Arrays.asList("manual")));
        ok("levels: 0..8 manual, 10 / 11 / 12 named, DICOM 13 none", "manual".equals(ProPictureSequences.gammaToken(0))
                && "manual".equals(ProPictureSequences.gammaToken(8)) && "bt1886".equals(ProPictureSequences.gammaToken(10))
                && "st2084".equals(ProPictureSequences.gammaToken(11)) && "hlg".equals(ProPictureSequences.gammaToken(12))
                && ProPictureSequences.gammaToken(9) == null && ProPictureSequences.gammaToken(13) == null);
        FakePro p = new FakePro();
        ok("manual on SDR sends 4 (2.2)", "manual".equals(ProPictureSequences.gammaSet(p, "manual"))
                && p.writes().equals(Arrays.asList("115 setTvGammaLevel(0,4)")));
        p.log.clear();
        p.gamma = 6;
        ok("manual while manual sends nothing (the value stays 2.4)", "manual".equals(ProPictureSequences.gammaSet(p, "manual"))
                && p.writes().isEmpty() && p.gamma == 6);
        p.log.clear();
        ok("ST 2084 on SDR content: refused, nothing sent", ProPictureSequences.gammaSet(p, "st2084") == null && p.writes().isEmpty());
        ok("BT.1886 on SDR sends 10", "bt1886".equals(ProPictureSequences.gammaSet(p, "bt1886")) && p.gamma == 10);
        p.log.clear();
        ok("the gamma value is refused unless manual (gamma_mutex)", ProPictureSequences.gammaIndexSet(p, "g2_4") == null
                && p.writes().isEmpty());
        p.gamma = 4;
        ok("manual: 2.4 sends 6", "g2_4".equals(ProPictureSequences.gammaIndexSet(p, "g2_4"))
                && p.writes().equals(Arrays.asList("115 setTvGammaLevel(0,6)")));
        ok("value tokens 1.8 .. 2.6 = levels 0..8", ProPictureSequences.GAMMA_INDEX_TOKENS.length == 9
                && "g1_8".equals(ProPictureSequences.gammaIndexToken(0)) && "g2_6".equals(ProPictureSequences.gammaIndexToken(8))
                && ProPictureSequences.gammaIndexToken(10) == null);
        p.hdrType = 1;
        p.gamma = 11;
        ok("HDR10: ST 2084 offered, BT.1886 refused", ProPictureSequences.gammaSet(p, "bt1886") == null
                && "st2084".equals(ProPictureSequences.gammaSet(p, "st2084")) && p.outOfRange == 0);
    }

    static void levelsAndSwitches() throws Exception {
        FakePro p = new FakePro();
        ok("noise auto: 29 set3DNR(0, 4), then 30", "auto".equals(ProPictureSequences.noiseSet(p, "auto"))
                && p.log.equals(Arrays.asList("29 set3DNR(0,4)", "30 get3DNR(0)")));
        ok("noise tokens = stock 0..4", Arrays.asList(ProPictureSequences.NOISE_TOKENS).equals(Arrays.asList("off", "low", "medium", "high", "auto")));
        p.log.clear();
        ok("local contrast strong: 45 setUcdLevel(0, 3), then 49", "high".equals(ProPictureSequences.localContrastSet(p, "high"))
                && p.log.equals(Arrays.asList("45 setUcdLevel(0,3)", "49 getUcdLevel(0)")));
        p.log.clear();
        ok("colour optimisation: 119 (0, true), then 112", ProPictureSequences.colorOptSet(p, true)
                && p.log.equals(Arrays.asList("119 setHsyPictureModeEnable(0,true)", "112 getHsyPictureModeEnable(0)")));
        p.log.clear();
        ok("tone mapping: 174 (0, 1), on only when 175 reads 1", ProPictureSequences.hdrMappingSet(p, true)
                && p.log.equals(Arrays.asList("174 ToggleHDRDyToneMapping(0,1)", "175 GetHDRDyToneMappingStatus(0)")));
        ok("tone mapping only for HDR10 outside IMAX (only_support_at_hdr10)", ProPictureSequences.hdrMappingAllowed(1, 10)
                && !ProPictureSequences.hdrMappingAllowed(0, 10) && !ProPictureSequences.hdrMappingAllowed(4, 10)
                && !ProPictureSequences.hdrMappingAllowed(2, 10) && !ProPictureSequences.hdrMappingAllowed(1, 2));
        boolean threw = false;
        try { ProPictureSequences.noiseSet(p, "max"); } catch (IllegalArgumentException e) { threw = true; }
        ok("an unknown level throws before any call", threw && p.outOfRange == 0);
    }

    static void elder() throws Exception {
        FakePro p = new FakePro();
        ok("off while the switch reads off", "off".equals(ProPictureSequences.elderRead(p)));
        p.log.clear();
        ok("medium from off: 180 (1), then 182 (1)", "medium".equals(ProPictureSequences.elderSet(p, "medium"))
                && p.writes().equals(Arrays.asList("180 setElderColorTone(1)", "182 setElderColorLevel(1)")));
        p.log.clear();
        ok("high while on: only the strength 182 (2)", "high".equals(ProPictureSequences.elderSet(p, "high"))
                && p.writes().equals(Arrays.asList("182 setElderColorLevel(2)")));
        p.log.clear();
        ok("off while on: 180 (0) only", "off".equals(ProPictureSequences.elderSet(p, "off"))
                && p.writes().equals(Arrays.asList("180 setElderColorTone(0)")));
        p.log.clear();
        ok("off while off sends nothing", "off".equals(ProPictureSequences.elderSet(p, "off")) && p.writes().isEmpty());
        ok("refused in the office (6, 25), performance (5) and colour accuracy (29) modes", !ProPictureSequences.elderAllowed(6)
                && !ProPictureSequences.elderAllowed(25) && !ProPictureSequences.elderAllowed(5) && !ProPictureSequences.elderAllowed(29)
                && ProPictureSequences.elderAllowed(10) && ProPictureSequences.elderAllowed(1) && ProPictureSequences.elderAllowed(40));
    }

    static void resets() throws Exception {
        FakePro p = new FakePro();
        ok("this mode: 164 (0, 0, 1) then (0, 0, 2)", ProPictureSequences.reset(p)
                && p.log.equals(Arrays.asList("164 ResetPictureToDefault(0,0,1)", "164 ResetPictureToDefault(0,0,2)")));
        p.log.clear();
        ok("every setting: 164 (0, -8, 0)", ProPictureSequences.resetAll(p)
                && p.log.equals(Arrays.asList("164 ResetPictureToDefault(0,-8,0)")) && p.outOfRange == 0);
    }

    /** The adapter: the rows on the RS30 and the X50, their refusals and the reset question. */
    static void adapter() throws Exception {
        FakePro pro = new FakePro();
        Mt9681FeaturesTest.Rig rs30 = new Mt9681FeaturesTest.Rig("G0155", new Rs30RowsTest.FakePicture(), pro);
        for (FeatureId f : new FeatureId[]{FeatureId.PICTURE_COLOR_TEMP, FeatureId.PICTURE_COLOR_OPT, FeatureId.PICTURE_GAMMA,
                FeatureId.PICTURE_GAMMA_INDEX, FeatureId.PICTURE_HDR_MAPPING, FeatureId.PICTURE_LOCAL_CONTRAST,
                FeatureId.PICTURE_NOISE, FeatureId.PICTURE_RESET, FeatureId.PICTURE_RESET_ALL, FeatureId.EYE_ELDER_COLOR}) {
            ok("RS30 and X50 implement " + f, rs30.f.implemented().contains(f)
                    && Mt9681Features.featuresOf("G0111").contains(f) && Mt9681Features.featuresOf("G0100").contains(f));
        }
        MenuState s = rs30.read();
        ok("RS30 read: every row, the gamma curves of SDR", "standard".equals(s.get(FeatureId.PICTURE_COLOR_TEMP))
                && "bt1886".equals(s.get(FeatureId.PICTURE_GAMMA)) && s.get(FeatureId.PICTURE_GAMMA_INDEX) == null
                && "medium".equals(s.get(FeatureId.PICTURE_NOISE)) && "off".equals(s.get(FeatureId.PICTURE_LOCAL_CONTRAST))
                && "off".equals(s.get(FeatureId.EYE_ELDER_COLOR))
                && Arrays.asList("bt1886", "manual").equals(s.options(FeatureId.PICTURE_GAMMA)));
        rs30.hal.picMode = 9;  // sport: the stock picture settings page opens (PictureSettingsRule), AI refuses it
        ok("RS30 balanced colour temperature", rs30.set(FeatureId.PICTURE_COLOR_TEMP, "balanced").kind == ResultKind.DONE
                && pro.lightMode == 17);
        Mt9681FeaturesTest.Rig x50 = new Mt9681FeaturesTest.Rig("G0111", null, new FakePro());
        x50.hal.picMode = 9;
        boolean threw = false;
        try { x50.f.setNow(FeatureId.PICTURE_COLOR_TEMP, "balanced"); } catch (IllegalArgumentException e) { threw = true; }
        ok("X50: balanced is not its stock colour temperature, nothing sent", threw);
        x50.hal.picMode = ProPictureSequences.MODE_OFFICE_X50;
        threw = false;
        try { x50.f.setNow(FeatureId.PICTURE_COLOR_TEMP, "balanced"); } catch (IllegalArgumentException e) { threw = true; }
        ok("X50 office mode: another model's colour temperature is still an error, not the office note", threw);
        rs30.hal.picMode = 25;
        pro.log.clear();
        Result r = rs30.set(FeatureId.PICTURE_COLOR_TEMP, "movie");
        ok("office mode: colour temperature refused with the office note, nothing sent", r.kind == ResultKind.REFUSED
                && "black_not_office".equals(r.reason) && pro.writes().isEmpty());
        rs30.hal.picMode = 5;
        r = rs30.set(FeatureId.EYE_ELDER_COLOR, "low");
        ok("performance mode: senior colour refused", r.kind == ResultKind.REFUSED && pro.writes().isEmpty());
        rs30.hal.picMode = 9;
        r = rs30.set(FeatureId.PICTURE_HDR_MAPPING, "on");
        ok("SDR: tone mapping refused with the HDR10 note", r.kind == ResultKind.REFUSED
                && "lumen_m_hdr10_only".equals(r.reason) && pro.writes().isEmpty());
        r = rs30.set(FeatureId.PICTURE_GAMMA_INDEX, "g2_0");
        ok("gamma value refused while BT.1886", r.kind == ResultKind.REFUSED && "lumen_m_gamma_refused".equals(r.reason));
        ok("both resets of the picture ask first, a value does not", rs30.f.confirm(FeatureId.PICTURE_RESET_ALL, null, s) != null
                && rs30.f.confirm(FeatureId.PICTURE_RESET, null, s) != null && rs30.f.confirm(FeatureId.PICTURE_GAMMA_INDEX, "g2_0", s) == null);
        pro.log.clear();
        ok("reset this mode: 164 (0, 0, 1), (0, 0, 2)", rs30.run(FeatureId.PICTURE_RESET).kind == ResultKind.DONE
                && pro.writes().equals(Arrays.asList("164 ResetPictureToDefault(0,0,1)", "164 ResetPictureToDefault(0,0,2)")));
        Mt9681FeaturesTest.Rig none = new Mt9681FeaturesTest.Rig("G0155", new Rs30RowsTest.FakePicture(), null);
        ok("no client: the rows read nothing and refuse", none.read().get(FeatureId.PICTURE_NOISE) == null
                && none.set(FeatureId.PICTURE_NOISE, "low").kind == ResultKind.REFUSED);
        // HDR content: stock hides colour optimisation and local contrast (PictureFactory isPlayingHdr)
        pro.hdrType = 1;
        pro.log.clear();
        MenuState h = rs30.read();
        r = rs30.set(FeatureId.PICTURE_LOCAL_CONTRAST, "high");
        Result r2 = rs30.set(FeatureId.PICTURE_COLOR_OPT, "on");
        ok("HDR: colour optimisation and local contrast hidden and refused, nothing sent",
                h.hiddenSet().contains(FeatureId.PICTURE_COLOR_OPT.id) && h.hiddenSet().contains(FeatureId.PICTURE_LOCAL_CONTRAST.id)
                && !h.hiddenSet().contains(FeatureId.PICTURE_NOISE.id) && r.kind == ResultKind.REFUSED && r2.kind == ResultKind.REFUSED
                && pro.writes().isEmpty());
        pro.hdrType = 0;
        ok("SDR: both shown", !rs30.read().hiddenSet().contains(FeatureId.PICTURE_COLOR_OPT.id));
        // a row the profile does not list: never read, never written, even with the client and the model's stock row
        java.util.Set<FeatureId> some = java.util.EnumSet.copyOf(Mt9681Features.featuresOf("G0155"));
        some.remove(FeatureId.PICTURE_NOISE);
        FakePro lone = new FakePro();
        X50ProPictureRows rows = new X50ProPictureRows(new X50RowsEnv(rs30.hal, rs30.hdmi, null, null, lone, null, null, null,
                (k, v) -> { }, "G0155", Mt9681FeaturesTest.DIRECT, Mt9681FeaturesTest.DIRECT, rs30.host, some,
                () -> MenuState.builder().build()));
        MenuState.Builder b = MenuState.builder();
        rows.readRows(b);
        r = rows.set(FeatureId.PICTURE_NOISE, "low");
        ok("a row outside the profile: not read, refused, nothing sent", b.build().get(FeatureId.PICTURE_NOISE) == null
                && b.build().get(FeatureId.PICTURE_LOCAL_CONTRAST) != null && r.kind == ResultKind.REFUSED && lone.writes().isEmpty());
        ok("no call outside the allow list ranges", pro.outOfRange == 0);
    }
}
