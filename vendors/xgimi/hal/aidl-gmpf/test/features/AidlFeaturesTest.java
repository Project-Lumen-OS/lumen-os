// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

/**
 * Host test of AidlFeatures (sh test/features/run.sh): the compile-time table against the stock G0130 feature.xml,
 * the G0148 file and model rule (Boost, user picture modes and the colour temperature list hidden), an unknown model
 * and a missing file (the model-dependent rows hidden, the rest kept), "off wins", require() for every state.
 * Plain Java, android.util.Log, android.os.SystemProperties and AidlCaller stubbed.
 */
public final class AidlFeaturesTest {
    private static int failed;

    private static void check(boolean ok, String what) {
        if (!ok) {
            failed++;
            System.out.println("FAIL " + what);
        }
    }

    private static void reset() {
        for (AidlFeatures.F f : AidlFeatures.F.values()) {
            f.offByFile = false;
            f.offByModel = false;
        }
    }

    private static AidlFeatures.State[] snapshot() {
        AidlFeatures.F[] v = AidlFeatures.F.values();
        AidlFeatures.State[] s = new AidlFeatures.State[v.length];
        for (int i = 0; i < v.length; i++) s[i] = AidlFeatures.state(v[i]);
        return s;
    }

    public static void main(String[] a) throws Exception {
        String xml = new String(Files.readAllBytes(Paths.get(a[0])), StandardCharsets.UTF_8);
        // the model rows are data: one model_features.tsv per argument after the two feature.xml files (run.sh: the
        // table of every model of the line in the registry), read together
        StringBuilder tables = new StringBuilder();
        for (int i = 2; i < a.length; i++) {
            tables.append(new String(Files.readAllBytes(Paths.get(a[i])), StandardCharsets.UTF_8)).append('\n');
        }
        AidlFeatures.rows(tables.toString());
        // every row of every table is taken as written (a row naming a feature that is not model-dependent is left out
        // with a warning, and that model would hide every model-dependent feature); no model has two rows
        check(android.util.Log.warnings == 0, "model rows: " + android.util.Log.warnings + " row(s) left out");
        java.util.Set<String> codes = new java.util.HashSet<>();
        for (String line : tables.toString().split("\n")) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            String code = line.split("\\s+")[0];
            check(codes.add(code), "model rows: two rows for " + code);
        }
        check(!codes.isEmpty(), "model rows: the tables have rows");
        check(java.util.Arrays.equals(AidlFeatures.modelOff("G0130"), new AidlFeatures.F[] {AidlFeatures.F.ANTI_RBE}),
                "model rows: G0130 hides ANTI_RBE");
        check(java.util.Arrays.equals(AidlFeatures.modelOff("G0148"), new AidlFeatures.F[] {AidlFeatures.F.BOOST,
                AidlFeatures.F.CUSTOM_PICTURE_MODE, AidlFeatures.F.COLOR_TEMP}), "model rows: G0148 hides Boost, Custom, colour temperature");
        // G0118 (dapenghm, 6.17.12): the G0148 tree plus a subwoofer-only sound switch, the G0148 feature.xml byte for byte
        check(java.util.Arrays.equals(AidlFeatures.modelOff("G0118"), AidlFeatures.modelOff("G0148")),
                "model rows: G0118 hides what G0148 hides");
        check(AidlFeatures.modelOff("G0119") == AidlFeatures.MODEL_SENSITIVE, "model rows: G0119 (no HB code) has no row, hides all");
        // 1. the stock file changes nothing: every switch agrees with the table
        reset();
        AidlFeatures.State[] before = snapshot();
        AidlFeatures.init("G0130", xml);
        AidlFeatures.State[] after = snapshot();
        for (int i = 0; i < before.length; i++) {
            if (AidlFeatures.F.values()[i] == AidlFeatures.F.ANTI_RBE) continue;      // the G0148 tree's own row, below
            check(before[i] == after[i], "stock feature.xml changed " + AidlFeatures.F.values()[i] + " " + before[i] + " -> " + after[i]);
        }
        check(!AidlFeatures.on(AidlFeatures.F.ANTI_RBE) && AidlFeatures.F.ANTI_RBE.offByModel && !AidlFeatures.F.ANTI_RBE.offByFile,
                "G0130: rainbow reduction hidden by the model rule (no picture_anti_rbe in dapengse)");
        check(android.util.Log.warnings <= 1, "stock feature.xml logged " + android.util.Log.warnings + " off switches (the model rule may log one)");
        // 2. the states the image relies on
        check(AidlFeatures.on(AidlFeatures.F.AUTO_KEYSTONE), "AUTO_KEYSTONE ON");
        check(AidlFeatures.on(AidlFeatures.F.MOVE_AK), "MOVE_AK ON");
        check(AidlFeatures.on(AidlFeatures.F.MANUAL_FOCUS), "MANUAL_FOCUS ON");
        check(AidlFeatures.on(AidlFeatures.F.PICTURE), "PICTURE ON");
        check(AidlFeatures.on(AidlFeatures.F.BOOST), "BOOST ON");
        // AREA picture (2026-10-30): the stock colour temperature list 0 / 16 (image_mode_4_color_temp_dapengse)
        check(AidlFeatures.on(AidlFeatures.F.COLOR_TEMP), "COLOR_TEMP ON");
        // 9.1 (2026-10-29): fit to screen with newAutoKst(11), and obstacle avoidance it switches on
        check(AidlFeatures.on(AidlFeatures.F.CURTAIN_FIT), "CURTAIN_FIT ON");
        check(AidlFeatures.on(AidlFeatures.F.OBSTACLE_AVOID), "OBSTACLE_AVOID ON");
        // hb-t8c: manual keystone after the 16 read / 64 + 15 one-step check on the device
        check(AidlFeatures.on(AidlFeatures.F.MANUAL_KEYSTONE), "MANUAL_KEYSTONE ON");
        // 2026-11-10 (4PDA): the 3.5 mm output row, stock getSupportWiredHeadphone (key absent in the G0130 file)
        check(AidlFeatures.on(AidlFeatures.F.WIRED_HEADPHONE), "WIRED_HEADPHONE ON");
        check(!xml.contains("support_wired_headphone"), "G0130 feature.xml has no support_wired_headphone (stock default true)");
        // 2026-11-04: game mode with the stock HB options 1 / 2 (display_gamemode_version=3)
        check(AidlFeatures.on(AidlFeatures.F.GAME_MODE), "GAME_MODE ON");
        check(AidlFeatures.on(AidlFeatures.F.EYE_PROTECTION), "EYE_PROTECTION ON");
        for (AidlFeatures.F f : new AidlFeatures.F[] {AidlFeatures.F.ZOOM_SHIFT, AidlFeatures.F.ROTATION,
                AidlFeatures.F.EQUALIZER, AidlFeatures.F.UI_RESOLUTION, AidlFeatures.F.MOTION}) {
            check(AidlFeatures.state(f) == AidlFeatures.State.PENDING, f + " PENDING");
            check(!AidlFeatures.on(f), f + " not on");
        }
        // hb-t5: optical zoom (9.3 zoom case) and the stock keystone reset (9.7)
        check(AidlFeatures.on(AidlFeatures.F.OPTICAL_ZOOM), "OPTICAL_ZOOM ON");
        check(AidlFeatures.on(AidlFeatures.F.KEYSTONE_RESET), "KEYSTONE_RESET ON");
        check(AidlFeatures.state(AidlFeatures.F.THREE_D) == AidlFeatures.State.OFF, "THREE_D OFF");
        // 3. require(): only ON passes
        for (AidlFeatures.F f : AidlFeatures.F.values()) {
            boolean threw = false;
            try {
                AidlFeatures.require(f, "test");
            } catch (NotOnHbException e) {
                threw = true;
            }
            check(threw == !AidlFeatures.on(f), "require(" + f + ") threw=" + threw);
        }
        // 4. off wins: a file that switches auto keystone off turns AUTO_KEYSTONE and MOVE_AK OFF, nothing turns ON
        reset();
        AidlFeatures.apply(xml.replace("support_kst_adjust_type\" value=\"2\"", "support_kst_adjust_type\" value=\"0\"")
                .replace("support_optical_zoom\" value=\"true\"", "support_optical_zoom\" value=\"false\"")
                .replace("display_gamemode_version\" value=\"3\"", "display_gamemode_version\" value=\"0\""));
        check(AidlFeatures.state(AidlFeatures.F.AUTO_KEYSTONE) == AidlFeatures.State.OFF, "AUTO_KEYSTONE off by file");
        check(AidlFeatures.state(AidlFeatures.F.MOVE_AK) == AidlFeatures.State.OFF, "MOVE_AK off by file");
        check(AidlFeatures.state(AidlFeatures.F.GAME_MODE) == AidlFeatures.State.OFF, "GAME_MODE off by file");
        check(AidlFeatures.state(AidlFeatures.F.OPTICAL_ZOOM) == AidlFeatures.State.OFF, "OPTICAL_ZOOM off by file");
        // 4b. support_Adaptived_AK=0 (no adaptive AK) turns fit to screen and obstacle avoidance OFF
        reset();
        AidlFeatures.apply(xml.replace("support_Adaptived_AK\" value=\"5\"", "support_Adaptived_AK\" value=\"0\""));
        check(AidlFeatures.state(AidlFeatures.F.CURTAIN_FIT) == AidlFeatures.State.OFF, "CURTAIN_FIT off by file");
        check(AidlFeatures.state(AidlFeatures.F.OBSTACLE_AVOID) == AidlFeatures.State.OFF, "OBSTACLE_AVOID off by file");
        check(AidlFeatures.on(AidlFeatures.F.AUTO_KEYSTONE), "AUTO_KEYSTONE untouched by support_Adaptived_AK");
        // 5. a file without the keys changes nothing
        reset();
        AidlFeatures.apply("<features/>");
        AidlFeatures.State[] empty = snapshot();
        for (int i = 0; i < before.length; i++) check(before[i] == empty[i], "empty file changed " + AidlFeatures.F.values()[i]);
        // 6. the config path is the unit's own model folder, never a free path
        check("/mnt/vendor/xgimiconfig/G0130/feature/feature.xml".equals(AidlFeatures.featureXml("G0130")), "G0130 path");
        check("/mnt/vendor/xgimiconfig/G0148/feature/feature.xml".equals(AidlFeatures.featureXml("G0148")), "G0148 path");
        for (String bad : new String[] {"", null, "G0130/../G0148", "g0130", "G013", "G01300", "../x"}) {
            check(AidlFeatures.featureXml(bad) == null, "no path for model " + bad);
        }
        // 7. G0148 (V6.17.12, dapengfhm): its own file says Boost 0; the model rule hides Boost, user picture modes and
        //    the colour temperature row (dapengfhm list 16 / 17); everything else is the G0130 menu
        String xml148 = new String(Files.readAllBytes(Paths.get(a[1])), StandardCharsets.UTF_8);
        reset();
        AidlFeatures.init("G0148", xml148);
        check("G0148".equals(AidlFeatures.model()), "model G0148");
        check(!AidlFeatures.on(AidlFeatures.F.BOOST), "G0148: BOOST hidden");
        check(AidlFeatures.F.BOOST.offByFile, "G0148: BOOST off by its feature.xml (support_brightness_boost=0)");
        check(!AidlFeatures.on(AidlFeatures.F.CUSTOM_PICTURE_MODE), "G0148: CUSTOM_PICTURE_MODE hidden");
        check(!AidlFeatures.on(AidlFeatures.F.COLOR_TEMP), "G0148: COLOR_TEMP hidden");
        check(AidlFeatures.on(AidlFeatures.F.ANTI_RBE), "G0148: ANTI_RBE shown (dapengfhm picture_anti_rbe)");
        check(AidlFeatures.on(AidlFeatures.F.ELDER_COLOR), "G0148: ELDER_COLOR shown (support_elder_color=true)");
        boolean threw = false;
        try { AidlFeatures.require(AidlFeatures.F.BOOST, "setBoost(true)"); } catch (NotOnHbException e) { threw = true; }
        check(threw, "G0148: require(BOOST) throws, setBoost(true) sends nothing");
        AidlFeatures.State[] g148 = snapshot();
        for (int i = 0; i < before.length; i++) {
            AidlFeatures.F f = AidlFeatures.F.values()[i];
            if (f == AidlFeatures.F.BOOST || f == AidlFeatures.F.CUSTOM_PICTURE_MODE || f == AidlFeatures.F.COLOR_TEMP) continue;
            if (f == AidlFeatures.F.ANTI_RBE) {
                check(g148[i] == AidlFeatures.State.ON, "ANTI_RBE: on on G0148 (dapengfhm picture_anti_rbe)");
                continue;
            }
            check(before[i] == g148[i], "G0148 changed " + f + " " + before[i] + " -> " + g148[i]);
        }
        // 7a. G0118 with the same file (its config folder holds the G0148 feature.xml byte for byte): the G0148 menu
        reset();
        AidlFeatures.init("G0118", xml148);
        AidlFeatures.State[] g118 = snapshot();
        check("G0118".equals(AidlFeatures.model()) && java.util.Arrays.equals(g118, g148), "G0118: every row as on the G0148");
        check(AidlFeatures.on(AidlFeatures.F.ANTI_RBE) && !AidlFeatures.on(AidlFeatures.F.BOOST), "G0118: rainbow reduction shown, Boost hidden");
        check("/mnt/vendor/xgimiconfig/G0118/feature/feature.xml".equals(AidlFeatures.featureXml("G0118")), "G0118 path");
        // 7b. the model rule alone hides them, even with the G0130 file (a G0148 that reads a wrong folder)
        reset();
        AidlFeatures.init("G0148", xml);
        check(!AidlFeatures.on(AidlFeatures.F.BOOST) && !AidlFeatures.on(AidlFeatures.F.COLOR_TEMP), "G0148 model rule without its file");
        // 7c. the G0148 file on a G0130 hides Boost (off wins), the model keeps colour temperature
        reset();
        AidlFeatures.init("G0130", xml148);
        check(!AidlFeatures.on(AidlFeatures.F.BOOST), "G0130 with Boost 0 in its file: BOOST off");
        check(AidlFeatures.on(AidlFeatures.F.COLOR_TEMP), "G0130: COLOR_TEMP kept");
        // 8. an unknown model (G0119, empty) or no readable file: the model-dependent rows hidden, the rest kept
        for (String m : new String[] {"G0119", "", "G0130"}) {
            reset();
            AidlFeatures.init(m, m.equals("G0130") ? null : xml);
            for (AidlFeatures.F f : AidlFeatures.MODEL_SENSITIVE) check(!AidlFeatures.on(f), "model '" + m + "' (file "
                    + (m.equals("G0130") ? "missing" : "G0130") + "): " + f + " hidden");
            check(AidlFeatures.on(AidlFeatures.F.AUTO_KEYSTONE) && AidlFeatures.on(AidlFeatures.F.PICTURE)
                    && AidlFeatures.on(AidlFeatures.F.MANUAL_FOCUS), "model '" + m + "': the rest of the table kept");
        }
        // 9. 2026-11-10: support_wired_headphone=false (stock getSupportWiredHeadphone) hides the 3.5 mm row
        reset();
        AidlFeatures.init("G0130", xml.replace("<feature key=\"support_brightness_boost\"",
                "<feature key=\"support_wired_headphone\" value=\"false\"/>\n        <feature key=\"support_brightness_boost\""));
        check(!AidlFeatures.on(AidlFeatures.F.WIRED_HEADPHONE), "support_wired_headphone=false: WIRED_HEADPHONE off");
        reset();
        if (failed > 0) {
            System.out.println("AidlFeaturesTest: " + failed + " failed");
            System.exit(1);
        }
        System.out.println("AidlFeaturesTest: ok (" + AidlFeatures.F.values().length + " features)");
    }
}
