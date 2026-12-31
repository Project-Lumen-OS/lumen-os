// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * When the stock closes its picture settings page (PictureSettingsRule, newsettings SettingMutexManager): the game mode, AI and Performance,
 * with which text, and on each model which rows are on that page at all.
 */
final class PictureSettingsRuleTest {
    private static final PictureSettingsRule.Layout ONE = PictureSettingsRule.ONE_PAGE, Z9X = PictureSettingsRule.BASIC_AND_PRO;

    private static final String G = PictureSettingsRule.NOTE_GAME, AI = PictureSettingsRule.NOTE_AI, PERF = PictureSettingsRule.NOTE_PERFORMANCE,
            AI_B = PictureSettingsRule.NOTE_AI_BASIC, PERF_B = PictureSettingsRule.NOTE_PERFORMANCE_BASIC;

    /** Game mode on or off, the number of the picture mode, the kind of content: what a press finds. */
    private static final int[][] cases = {{1, 10, 0}, {0, 9, 0}, {0, 10, 0}, {0, 5, 2}};

    private static String why(Boolean game, Integer pm, Integer hdr) {
        return PictureSettingsRule.why(ONE, FeatureId.PQ_BRIGHTNESS, game, pm, hdr);
    }

    static List<PictureSettingsRule.Layout> layouts() { return List.of(ONE, Z9X); }

    private static String note(PictureSettingsRule.Layout l, FeatureId f, Boolean game, Integer pm, Integer hdr) {
        ProjectorFeatures.Note n = PictureSettingsRule.blocked(l, f, game, pm, hdr);
        return n == null ? null : n.res;
    }

    @Test void theGameModeClosesOnlyTheRowsWithDelay() throws Exception {
        // the stock order: game, then AI (exactly 10), then Performance (5); AI / Performance not with Dolby Vision
        assertWithMessage("standard SDR opens").that(why(false, 1, 0)).isNull();
        // TITAN testers 2026-11-19: in game mode only the rows that add delay stay closed (stock closes the whole page)
        assertWithMessage("game mode on: brightness opens").that(why(true, 1, 0)).isNull();
        assertWithMessage("game mode on in AI: the AI lock").that(why(true, 10, 0)).isEqualTo(AI);
        assertWithMessage("game mode on in Performance with Dolby Vision: opens").that(why(true, 5, 2)).isNull();
        FeatureId memc = FeatureId.PICTURE_MEMC;
        assertWithMessage("game mode on: motion compensation refused").that(PictureSettingsRule.why(ONE, memc, true, 1, 0)).isEqualTo(G);
        assertWithMessage("game before AI for a row that adds delay").that(PictureSettingsRule.why(ONE, memc, true, 10, 0)).isEqualTo(G);
        assertWithMessage("game even with Dolby Vision for a row that adds delay").that(PictureSettingsRule.why(ONE, memc, true, 5, 2)).isEqualTo(G);
        for (FeatureId f : FeatureId.values()) {
            boolean slow = f == memc || f == FeatureId.PICTURE_NOISE || f == FeatureId.PICTURE_SUPER_RES
                    || f == FeatureId.PICTURE_ULTRA120 || f.parent == memc;
            assertWithMessage(f + (slow ? " adds delay" : " adds no delay")).that(PictureSettingsRule.gameLatency(f) == slow).isTrue();
        }
    }

    @Test void aiAndPerformanceCloseThePageButNotForDolbyVision() throws Exception {
        assertWithMessage("AI 10 refuses").that(why(false, 10, 0)).isEqualTo(AI);
        assertWithMessage("AI 10 with the game read missing").that(why(null, 10, 0)).isEqualTo(AI);
        assertWithMessage("AI 10 with the content read missing").that(why(false, 10, null)).isEqualTo(AI);
        assertWithMessage("AI 10 with HDR10").that(why(false, 10, 1)).isEqualTo(AI);
        assertWithMessage("AI with Dolby Vision opens").that(why(false, 10, 2)).isNull();
        for (int s = 11; s <= 17; s++) assertWithMessage("raw " + s + " is not 10 (stock tests 10 only, the vendor reads 10 in every AI scene)").that(why(false, s, 0)).isNull();
        assertWithMessage("Performance refuses").that(why(false, 5, 0)).isEqualTo(PERF);
        assertWithMessage("Performance with HDR Vivid").that(why(false, 5, 6)).isEqualTo(PERF);
        assertWithMessage("Performance with Dolby Vision opens").that(why(false, 5, 2)).isNull();
        for (int m : new int[]{1, 4, 9, 25, 26, 29}) assertWithMessage("mode " + m + " opens").that(why(false, m, 0)).isNull();
        assertWithMessage("nothing read never refuses").that(why(null, null, null)).isNull();
        assertWithMessage("picture mode not read never refuses").that(why(false, null, 0)).isNull();
    }

    @Test void onlyWhatDecidesIsRead() throws Exception {
        // stock reads lazily: the game state first, the picture mode only with the game off, the content only in AI /
        // Performance; a row off the pages reads nothing
        List<String> log = new ArrayList<>();
        String[][] reads = {{"game"}, {"game", "mode"}, {"game", "mode", "hdr"}, {"game", "mode", "hdr"}};
        for (int i = 0; i < cases.length; i++) {
            int[] c = cases[i];
            log.clear();
            PictureSettingsRule.check(ONE, FeatureId.PICTURE_MEMC, () -> { log.add("game"); return c[0] == 1; },
                    () -> { log.add("mode"); return c[1]; }, () -> { log.add("hdr"); return c[2]; });
            assertWithMessage("reads of game " + c[0] + " mode " + c[1]).that(String.join(",", log)).isEqualTo(String.join(",", reads[i]));
        }
        log.clear();
        assertWithMessage("a row off the page")
                .that(PictureSettingsRule.check(ONE, FeatureId.LAMP, () -> { log.add("game"); return true; }, () -> { log.add("mode"); return 10; }, () -> { log.add("hdr"); return 0; })).isNull();
        assertWithMessage("a row off the page reads nothing: " + log).that(log.isEmpty()).isTrue();
        try {
            PictureSettingsRule.check(ONE, FeatureId.PICTURE_MEMC, () -> false, () -> { throw new Exception("34"); }, () -> 0);
            assertWithMessage("a failed read reaches the adapter").fail();
        } catch (Exception e) {
            assertWithMessage("a failed read reaches the adapter").that(e.getMessage()).isEqualTo("34");
        }
    }

    @Test void everyRowOfTheOnePage() throws Exception {
        // one image_mode_setting page (HB and MT9681 trees): every row with the professional texts
        for (FeatureId f : new FeatureId[]{FeatureId.PICTURE_PQ, FeatureId.PQ_BRIGHTNESS, FeatureId.PQ_CONTRAST,
                FeatureId.PQ_SATURATION, FeatureId.PQ_SHARPNESS, FeatureId.PICTURE_MEMC, FeatureId.PICTURE_COLOR_TEMP,
                FeatureId.PICTURE_PRO, FeatureId.PICTURE_RESET, FeatureId.PICTURE_WB2_RED_GAIN, FeatureId.PICTURE_GAMMA,
                FeatureId.PICTURE_NOISE, FeatureId.PICTURE_DYNAMIC_BLACK, FeatureId.PICTURE_AUTO_SWITCH,
                FeatureId.PICTURE_HDR_SCREEN_GAIN, FeatureId.PICTURE_CC_HUE}) {
            assertWithMessage(f + " is on the page").that(PictureSettingsRule.onPage(ONE, f)).isTrue();
            assertWithMessage(f + " refused in AI").that(note(ONE, f, false, 10, 0)).isEqualTo(AI);
            assertWithMessage(f + " refused in Performance").that(note(ONE, f, false, 5, 0)).isEqualTo(PERF);
            assertWithMessage(f + " raw 16 is not 10 (never read: the vendor reads 10 in every AI scene)").that(note(ONE, f, false, 16, 0)).isNull();
        }
        assertWithMessage("Ultra 120 is not on image_mode_setting").that(PictureSettingsRule.onPage(ONE, FeatureId.PICTURE_ULTRA120)).isFalse();
    }

    @Test void theTwoPagesOfTheZ9xHaveTheirOwnTexts() throws Exception {
        // picture mode 3.0 (Z9X dapeng tree): the basic page and the professional page, each with its own texts
        FeatureId[] basic = {FeatureId.PICTURE_PQ, FeatureId.PQ_BRIGHTNESS, FeatureId.PQ_CONTRAST, FeatureId.PQ_SATURATION,
                FeatureId.PQ_SHARPNESS, FeatureId.PICTURE_COLOR_TEMP, FeatureId.PICTURE_MEMC, FeatureId.PICTURE_RESET,
                FeatureId.PICTURE_AUTO_SWITCH};
        FeatureId[] pro = {FeatureId.PICTURE_PRO, FeatureId.PICTURE_AI_CONTRAST, FeatureId.PICTURE_SUPER_RES,
                FeatureId.PICTURE_ULTRA120, FeatureId.PICTURE_WB2_RED_GAIN, FeatureId.PICTURE_GAMUT, FeatureId.PICTURE_GAMMA,
                FeatureId.PICTURE_NOISE, FeatureId.PICTURE_DYNAMIC_BLACK, FeatureId.PICTURE_CC_HUE};
        // the Z9X 1.0.10 PanelRules.basicOrPro cases (test/rules PanelRulesTest), the same decisions with the stock texts
        // (game mode on: the rows that add delay take the game text, the others decide as with the game off)
        Object[][] pins = {{false, 1, 0, null, null}, {true, 1, 0, G, G, null, null}, {true, 10, 0, G, G, AI_B, AI},
                {false, 10, 0, AI_B, AI}, {false, 16, 0, null, null}, {false, 10, 2, null, null}, {false, 5, 0, PERF_B, PERF},
                {false, 5, 2, null, null}, {null, 1, 0, null, null}, {false, null, 0, null, null}};
        for (Object[] p : pins) {
            String what = " game " + p[0] + " mode " + p[1] + " content " + p[2];
            for (FeatureId f : basic) assertWithMessage(f + what)
                    .that(note(Z9X, f, (Boolean) p[0], (Integer) p[1], (Integer) p[2])).isEqualTo(p.length > 5 && !PictureSettingsRule.gameLatency(f) ? p[5] : p[3]);
            for (FeatureId f : pro) assertWithMessage(f + what)
                    .that(note(Z9X, f, (Boolean) p[0], (Integer) p[1], (Integer) p[2])).isEqualTo(p.length > 5 && !PictureSettingsRule.gameLatency(f) ? p[6] : p[4]);
        }
        assertWithMessage("the Z9X tree has no HDR enhancement page").that(PictureSettingsRule.onPage(Z9X, FeatureId.PICTURE_HDR)).isFalse();
    }

    @Test void theRowsBesideThePagesAreNeverRefused() throws Exception {
        for (PictureSettingsRule.Layout l : layouts()) {
            for (FeatureId f : new FeatureId[]{FeatureId.LAMP, FeatureId.BOOST,
                    FeatureId.PICTURE_RESET_ALL, FeatureId.PICTURE_ASPECT, FeatureId.PICTURE_3D, FeatureId.HDMI_EDID,
                    FeatureId.HDMI_RANGE, FeatureId.SOUND_MODE, FeatureId.GAME_MODE, FeatureId.PICTURE_ANTI_RBE,
                    FeatureId.PICTURE_STYLE_FILTER, FeatureId.PICTURE_DV_SCREEN, FeatureId.PICTURE_DV_SCREEN_SIZE}) {
                assertWithMessage(f + " is not on a page").that(PictureSettingsRule.onPage(l, f)).isFalse();
                assertWithMessage(f + " never refused by the rule").that(note(l, f, true, 10, 0)).isNull();
            }
            assertWithMessage("null is not on a page").that(PictureSettingsRule.onPage(l, null)).isFalse();
        }
    }

    @Test void theNoteIsTheToastOfTheStock() throws Exception {
        ProjectorFeatures.Note n = PictureSettingsRule.blocked(ONE, FeatureId.PQ_BRIGHTNESS, false, 5, 0);
        assertWithMessage("the note is the stock plain toast, no row title").that(n != null && n.toast && n.title == null && PERF.equals(n.res)).isTrue();
    }

    @Test void aKeptReadDecidesAsAFreshOne() throws Exception {
        // a kept read (an adapter that checks the press before anything moves from its last state read): read as stock
        // reads, the game state first, the picture mode only with the game off, the content only in AI / Performance
        // (the picture mode is read with the game on too: the rows without delay open in game mode)
        List<String> log = new ArrayList<>();
        String[][] kept = {{"game", "mode", "hdr"}, {"game", "mode"}, {"game", "mode", "hdr"}, {"game", "mode", "hdr"}};
        for (int i = 0; i < cases.length; i++) {
            int[] c = cases[i];
            log.clear();
            PictureSettingsRule.Reads r = PictureSettingsRule.Reads.read(() -> { log.add("game"); return c[0] == 1; },
                    () -> { log.add("mode"); return c[1]; }, () -> { log.add("hdr"); return c[2]; });
            assertWithMessage("kept reads of game " + c[0] + " mode " + c[1]).that(String.join(",", log)).isEqualTo(String.join(",", kept[i]));
            String want = PictureSettingsRule.why(ONE, FeatureId.PICTURE_COLOR_TEMP, c[0] == 1, c[1], c[2]);
            ProjectorFeatures.Note k = PictureSettingsRule.blocked(ONE, FeatureId.PICTURE_COLOR_TEMP, r);
            assertWithMessage("kept reads decide as the fresh ones, game " + c[0] + " mode " + c[1]).that(k == null ? null : k.res).isEqualTo(want);
            assertWithMessage("a kept read refuses with the toast").that(k == null || k.toast).isTrue();
        }
        PictureSettingsRule.Reads ai = PictureSettingsRule.Reads.read(() -> false, () -> 10, () -> 0);
        assertWithMessage("kept AI read: a slider is locked").that(PictureSettingsRule.blocked(ONE, FeatureId.PQ_SATURATION, ai).res).isEqualTo(AI);
        assertWithMessage("kept AI read: the Z9X basic text").that(PictureSettingsRule.blocked(Z9X, FeatureId.PICTURE_COLOR_TEMP, ai).res).isEqualTo(AI_B);
        assertWithMessage("kept AI read: the picture mode stays free").that(PictureSettingsRule.blocked(ONE, FeatureId.PICTURE_MODE, ai)).isNull();
        assertWithMessage("kept AI read: reset all stays free").that(PictureSettingsRule.blocked(ONE, FeatureId.PICTURE_RESET_ALL, ai)).isNull();
        assertWithMessage("kept AI read: the light stays free").that(PictureSettingsRule.blocked(ONE, FeatureId.LAMP, ai)).isNull();
        assertWithMessage("no kept read never refuses").that(PictureSettingsRule.blocked(ONE, FeatureId.PQ_BRIGHTNESS, (PictureSettingsRule.Reads) null)).isNull();
        PictureSettingsRule.Reads scene = PictureSettingsRule.Reads.read(() -> false, () -> 16, () -> 0);
        assertWithMessage("kept read of the AI film scene opens").that(PictureSettingsRule.blocked(ONE, FeatureId.PQ_BRIGHTNESS, scene)).isNull();
        try {
            PictureSettingsRule.Reads.read(() -> false, () -> 10, () -> { throw new Exception("78"); });
            assertWithMessage("a failed kept read reaches the adapter").fail();
        } catch (Exception e) {
            assertWithMessage("a failed kept read reaches the adapter").that(e.getMessage()).isEqualTo("78");
        }
    }

    /**
     * The picture mode list in game mode (stock SettingMutexManager image_mode_4_state / image_mode_3_state /
     * image_mode_state, every family): refused with the game text while 148 / 55 reads state 0, in every picture mode
     * and content kind, open otherwise; only the game state is read, and a missing read never refuses.
     */
    @ParameterizedTest @MethodSource("layouts")
    void thePictureModeListIsClosedInTheGameMode(PictureSettingsRule.Layout l) throws Exception {
        FeatureId pm = FeatureId.PICTURE_MODE;
        assertWithMessage("the picture mode list is closed in game mode").that(PictureSettingsRule.gamePictureMode(pm)).isTrue();
        assertWithMessage("the picture mode list is not on a picture settings page").that(PictureSettingsRule.onPage(l, pm)).isFalse();
        for (int m : new int[]{1, 2, 4, 5, 9, 10, 16, 29}) {
            for (int hdr : new int[]{0, 1, 2, 6}) {
                assertWithMessage("game on: picture mode " + m + " content " + hdr + " refused").that(note(l, pm, true, m, hdr)).isEqualTo(G);
                assertWithMessage("game off: picture mode " + m + " content " + hdr + " opens").that(note(l, pm, false, m, hdr)).isNull();
            }
        }
        assertWithMessage("game state not read: the list opens").that(note(l, pm, null, 2, 1)).isNull();
        List<String> log = new ArrayList<>();
        PictureSettingsRule.check(l, pm, () -> { log.add("game"); return true; }, () -> { log.add("mode"); return 2; },
                () -> { log.add("hdr"); return 1; });
        assertWithMessage("the picture mode list reads the game state only").that(String.join(",", log)).isEqualTo("game");
        for (FeatureId f : FeatureId.values()) {
            if (f != pm) assertWithMessage(f + " is not the picture mode list").that(PictureSettingsRule.gamePictureMode(f)).isFalse();
        }
    }

    /**
     * The user's report (2026-11-30): HDR10, picture mode Cinema (2) with motion compensation on, then the game mode on.
     * Stock closes the picture mode list and the professional page with motion compensation while the game runs; Lumen
     * keeps the other rows of the page open (TITAN testers) but must close the picture mode list and motion compensation,
     * so nothing can load the Cinema picture with its motion compensation under the running game mode. Game off: both
     * open again.
     */
    @Test void theCinemaPictureCannotComeUnderARunningGame() {
        final int cinema = 2, hdr10 = 1;
        for (PictureSettingsRule.Layout l : layouts()) {
            assertWithMessage("HDR10 Cinema, game off: picture mode open").that(note(l, FeatureId.PICTURE_MODE, false, cinema, hdr10)).isNull();
            assertWithMessage("HDR10 Cinema, game off: motion compensation open").that(note(l, FeatureId.PICTURE_MEMC, false, cinema, hdr10)).isNull();
            assertWithMessage("HDR10 Cinema, game on: picture mode closed").that(note(l, FeatureId.PICTURE_MODE, true, cinema, hdr10)).isEqualTo(G);
            assertWithMessage("HDR10 Cinema, game on: motion compensation closed").that(note(l, FeatureId.PICTURE_MEMC, true, cinema, hdr10)).isEqualTo(G);
            assertWithMessage("game on, the vendor's game picture: picture mode closed").that(note(l, FeatureId.PICTURE_MODE, true, 4, hdr10)).isEqualTo(G);
            assertWithMessage("game off again: picture mode open").that(note(l, FeatureId.PICTURE_MODE, false, cinema, hdr10)).isNull();
            PictureSettingsRule.Layout own = l.withGamePicture();
            for (int before : new int[]{PictureSettingsRule.MODE_AI, PictureSettingsRule.MODE_PERFORMANCE}) {
                assertWithMessage("game on, mode " + before + ": the page of that mode")
                        .that(note(l, FeatureId.PICTURE_DYNAMIC_CONTRAST, true, before, hdr10)).isNotNull();
                assertWithMessage("game on, a game picture of its own: mode " + before + " locks nothing")
                        .that(note(own, FeatureId.PICTURE_DYNAMIC_CONTRAST, true, before, hdr10)).isNull();
                assertWithMessage("game off: as stock")
                        .that(note(own, FeatureId.PICTURE_DYNAMIC_CONTRAST, false, before, hdr10)).isEqualTo(note(l, FeatureId.PICTURE_DYNAMIC_CONTRAST, false, before, hdr10));
                assertWithMessage("game state not read: as stock")
                        .that(note(own, FeatureId.PICTURE_DYNAMIC_CONTRAST, null, before, hdr10)).isEqualTo(note(l, FeatureId.PICTURE_DYNAMIC_CONTRAST, null, before, hdr10));
                assertWithMessage("game on: the rows with delay stay closed").that(note(own, FeatureId.PICTURE_MEMC, true, before, hdr10)).isEqualTo(G);
                assertWithMessage("game on: the picture mode list stays closed").that(note(own, FeatureId.PICTURE_MODE, true, before, hdr10)).isEqualTo(G);
            }
        }
    }

    /**
     * AI parity per model: every row of devices/&lt;c&gt;/menu.json in the AI picture mode
     * as the vendor reports it (getPictureMode reads 10 while any AI scene runs, vendor logs of the Z9X, HB and X50),
     * game off, SDR. Refused exactly when the row sits on that model's stock picture settings page (tree
     * image_mode_setting, Z9X image_mode_basic_setting / image_mode_prof_setting), with that page's text. The rows
     * outside it (light, Boost, iris, picture mode, reset all, 3D and Lumen's Turn off DBLE / Original frame rate / rainbow reduction in
     * 3D under it, Full frame to black, Dynamic laser, aspect, anti
     * rainbow and its TITAN mode, Dolby curtain, colour filter) and every sound row stay free: no stock newsettings has an
     * AI sound rule. The Play 6 keeps its own dayao rule. The Lumen page Picture on all inputs is no stock row either: its
     * switch always answers, and a copy or an undo in a closed page gives the stock note itself (InputCopy.lockOf,
     * InputCopyTest 6).
     */
    @Test void whatIsClosedInAiOnEachModel() {
        Set<String> x50Off = new HashSet<>(Arrays.asList("picture.mode", "picture.3d",
                "picture.anti_rbe", "picture.anti_rbe_mode", "picture.aspect", "picture.dv_screen", "picture.dv_screen.gain",
                "picture.dv_screen.size",
                "picture.iris", "picture.iris_format", "picture.iris_light", "picture.reset_all", "picture.settings", "picture.style_filter",
                "picture.custom_new", "picture.dble_off_3d", "picture.native_fps_off_3d", "picture.anti_rbe_off_3d"));
        Set<String> hbOff = new HashSet<>(Arrays.asList("picture.mode", "picture.aspect",
                "picture.reset_all", "picture.anti_rbe", "picture.custom_new"));
        Set<String> z9xOff = new HashSet<>(Arrays.asList("picture.mode", "picture.3d",
                "picture.dble_off_3d", "picture.native_fps_off_3d", "picture.aspect", "picture.reset_all", "picture.style_filter"));
        Set<String> z9xBasic = new HashSet<>(Arrays.asList("picture.pq", "picture.color_temp",
                "picture.memc", "picture.reset", "picture.auto_switch"));
        for (String in : new String[]{"picture.inputs", "picture.inputs.same", "picture.inputs.copy", "picture.inputs.undo",
                "picture.inputs.game"}) {
            x50Off.add(in);
            hbOff.add(in);
            z9xOff.add(in);
        }
        String[][] models = {{"g0111", "x50"}, {"g0100", "x50"}, {"g0155", "x50"}, {"g0170", "x50"}, {"h0061", "x50"}, {"h0062", "x50"}, {"h0063", "x50"},
                {"g0130", "hb"}, {"g0082", "z9x"}};
        for (String[] m : models) {
            MenuProfile menu = Model.of(m[0]).menu;
            boolean z9x = "z9x".equals(m[1]);
            PictureSettingsRule.Layout l = z9x ? PictureSettingsRule.BASIC_AND_PRO : PictureSettingsRule.ONE_PAGE;
            Set<String> off = z9x ? z9xOff : "hb".equals(m[1]) ? hbOff : x50Off;
            int rows = 0;
            for (FeatureId f : pictureAndSound(menu)) {
                String t = f.id;
                rows++;
                String want = !t.startsWith("picture.") || off.contains(t) ? null
                        : z9x && z9xBasic.contains(t) ? AI_B : AI;
                assertWithMessage(m[0] + " " + t + " in AI").that(note(l, f, false, 10, 0)).isEqualTo(want);
                if (t.startsWith("sound.")) assertWithMessage(m[0] + " " + t + " has no AI rule").that(PictureSettingsRule.onPage(l, f)).isFalse();
            }
            assertWithMessage(m[0] + " menu.json rows read: " + rows).that(rows > 10).isTrue();
            boolean hasAi = menu.options(FeatureId.PICTURE_MODE).contains("ai");
            assertWithMessage(m[0] + " AI picture mode offered as on stock (TITAN trees have none)").that(hasAi == !m[0].startsWith("h006")).isTrue();
        }
    }

    /** The rows of a model that the picture mode could close. */
    private static List<FeatureId> pictureAndSound(MenuProfile menu) {
        List<FeatureId> out = new ArrayList<>();
        for (FeatureId f : menu.features()) if (f.id.matches("(picture|sound|lamp|boost|game).*")) out.add(f);
        return out;
    }

    /** Picture mode wire of Colour accuracy (stock image_mode_prof_color_accuracy, other 29) on every model with it. */
    private static final int COLOR_ACCURACY = 29;

    /**
     * Colour accuracy parity per model: stock newsettings has no Colour accuracy rule on any picture row (HB G0130
     * v6.16.24 and G0148 v6.17.12, Z9X v6.15.62, X50 v1.2.64: SettingMutexManager image_mode_setting refuses only the
     * game mode, AI 10 and Performance 5; isProfColorAccurate feeds only the auto switch and motion compensation
     * visibility and, on v6.17.12 and the X50, the elderly colour row of More), the trees give brightness, contrast,
     * saturation and sharpness no support list, PictureViewModel writes setPictureItem with no mode test, and the
     * vendor xgimipq.db keeps them per picture mode for 29 like Standard (settings_field_info) with no interceptor.
     * The page reads no input source, so HDMI and apps share one answer: every row free for SDR, HDR10, HLG and HDR10+
     * (the content Colour accuracy is offered for), and the game mode text on the page rows while the game mode runs.
     */
    @Test void colourAccuracyClosesNoRow() throws Exception {
        String[] models = {"g0111", "g0100", "g0155", "g0130", "g0082"};
        int[] contents = {0, 1, 4, 5};                                  // SDR, HDR10, HLG, HDR10+ (getHdrType)
        for (String model : models) {
            MenuProfile menu = Model.of(model).menu;
            assertWithMessage(model + " offers Colour accuracy for SDR, HDR and HDR10 as the stock support list")
                    .that(new HashSet<>(menu.support(FeatureId.PICTURE_MODE, "color_accuracy")).equals(EnumSet.of(ContentKind.SDR, ContentKind.HDR, ContentKind.HDR10))).isTrue();
            PictureSettingsRule.Layout l = "g0082".equals(model) ? PictureSettingsRule.BASIC_AND_PRO
                    : PictureSettingsRule.ONE_PAGE;
            int rows = 0;
            for (FeatureId f : pictureAndSound(menu)) {
                rows++;
                List<FeatureId> ids = new ArrayList<>();
                if (f == FeatureId.PICTURE_PQ) {
                    ids.add(FeatureId.PQ_BRIGHTNESS);
                    ids.add(FeatureId.PQ_CONTRAST);
                    ids.add(FeatureId.PQ_SATURATION);
                    ids.add(FeatureId.PQ_SHARPNESS);
                } else {
                    ids.add(f);
                }
                for (FeatureId id : ids) {
                    for (int hdr : contents) {
                        String at = model + " " + id + " in Colour accuracy, hdr type " + hdr;
                        assertWithMessage(at + ", game off").that(note(l, id, false, COLOR_ACCURACY, hdr)).isNull();
                        assertWithMessage(at + ", game not read").that(note(l, id, null, COLOR_ACCURACY, hdr)).isNull();
                        assertWithMessage(at + ", game mode on (the picture mode list and the rows that add delay stay closed)")
                                .that(note(l, id, true, COLOR_ACCURACY, hdr)).isEqualTo(PictureSettingsRule.gamePictureMode(id) || PictureSettingsRule.onPage(l, id) && PictureSettingsRule.gameLatency(id) ? G : null);
                    }
                    PictureSettingsRule.Reads r = PictureSettingsRule.Reads.read(() -> false, () -> COLOR_ACCURACY,
                            () -> { throw new IllegalStateException("content read outside AI and Performance"); });
                    assertWithMessage(model + " " + id + " kept Colour accuracy read").that(PictureSettingsRule.blocked(l, id, r)).isNull();
                }
            }
            assertWithMessage(model + " menu.json rows read: " + rows).that(rows > 10).isTrue();
        }
    }
}
