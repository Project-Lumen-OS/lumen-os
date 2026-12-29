// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.lumen.menu.FeatureId;
import org.lumen.menu.Known;
import org.lumen.menu.MenuState;
import org.lumen.menu.PictureSettingsRule;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.projector.picture.ModelTables;

import java.util.Set;

/**
 * The menu of the HIDL gmpf projectors on GmpfRules: what the picture mode, colour temperature and motion rows show for a
 * vendor answer, and the rows of the stock picture settings pages through the shared PictureSettingsRule (the stock text of
 * the row's page, the reads that answer before the rule).
 */
public final class HidlStockTest {
    private static void eq(String what, Object want, Object got) { assertWithMessage(what).that(got).isEqualTo(want); }

    @BeforeEach
    void theZ9x() { ModelTables.use("g0082"); }

    private static MenuState state(Snapshot in) {
        in.picture = GmpfRules.pictureNow(in.pictureMode, Set.of(), null);
        return GmpfRules.state(HidlStock.STOCK, in, (name, args) -> name, Set.of());
    }

    private static Note blocked(FeatureId f, String value, Snapshot in) { return HidlStock.STOCK.refusal(f, value, in); }

    private static Note locked(FeatureId f, Snapshot in) { return GmpfRules.page(HidlStock.STOCK, f, in); }

    private static String mode(Integer raw) { return state(in(false, raw, 0)).get(FeatureId.PICTURE_MODE); }

    private static String colorTemp(Integer lumensMode) {
        Snapshot in = in(false, 1, 0);
        in.lumensMode = lumensMode;
        return state(in).get(FeatureId.PICTURE_COLOR_TEMP);
    }

    @Test
    void thePictureModeHasTheNameOfTheModelsOwnTree() {
        eq("Standard on the Z9X", "standard", mode(1));
        for (int scene = 10; scene <= 17; scene++) eq("scene " + scene, "ai", mode(scene));
        eq("Office", "office", mode(25));
        ModelTables.use("g0063");                                        // an RS 20: 1 is Movie in its tree
        eq("1 on the RS 20", "movie", mode(1));
        eq("IMAX Enhanced, which Lumen does not offer there", "other", mode(2));
        eq("sport on the RS 20", "sport", mode(9));
        ModelTables.use("g0070");                                        // the T10 has no Office either
        eq("Office on the T10", "other", mode(25));
    }

    /** A getter that never answers is of a unit without the thing. One that has answered before has failed: the user reads a dash, and the row does not jump away. */
    @Test
    void aRowThatHadAValueStaysWithoutOne() {
        Snapshot in = in(false, 1, 0);
        in.source = Snapshot.MEDIA;
        in.put(FeatureId.PICTURE_AI_CONTRAST, null);
        in.put(FeatureId.PICTURE_MEMC, null);
        MenuState never = state(in), before = GmpfRules.state(HidlStock.STOCK, in, (name, args) -> name, Set.of("picture.ai_contrast", "picture.memc", "hdmi.range"));
        for (FeatureId f : new FeatureId[] {FeatureId.PICTURE_AI_CONTRAST, FeatureId.PICTURE_MEMC}) {
            eq(f + " never read", Known.ABSENT, never.known(f));
            eq(f + " read before", Known.FAILED, before.known(f));
        }
        eq("a row of the HDMI inputs, off HDMI", Known.ABSENT, before.known(FeatureId.HDMI_RANGE));
    }

    @Test
    void theGamePictureIsNamedAndAModeNobodyKnowsIsOther() {
        eq("the game picture", "game", mode(4));
        eq("an id outside the list", "other", mode(7));
        eq("not read", null, mode(null));
        // the row of the game picture is there, its list stays closed with the stock note
        eq("the list in Game", "blocked_game", note(FeatureId.PICTURE_MODE, null, in(null, 4, 0)));
        eq("a step in Game", "blocked_game", note(FeatureId.PICTURE_MODE, "sport", in(null, 4, 0)));
        eq("the list from an unknown mode", null, note(FeatureId.PICTURE_MODE, null, in(false, 7, 0)));
    }

    /** The two of Dolby Vision are there on the RS 20 and the T10 that have them. The Z9X and the others say why their list is closed. */
    @Test
    void aFilmInDolbyVisionLeavesOnlyItsOwnModesOpen() {
        Snapshot plain = in(false, 9, 2), dolby = in(false, 101, 2);
        plain.picture = GmpfRules.pictureNow(9, Set.of(), null);
        dolby.picture = GmpfRules.pictureNow(101, Set.of(), "dv_dark");
        for (String press : new String[] {null, "sport", "dv_bright"}) eq("without them, " + press, "rules_dv_active", note(FeatureId.PICTURE_MODE, press, plain));
        eq("the list", null, note(FeatureId.PICTURE_MODE, null, dolby));
        eq("the other one", null, note(FeatureId.PICTURE_MODE, "dv_bright", dolby));
        eq("any other mode", "rules_dv_active", note(FeatureId.PICTURE_MODE, "sport", dolby));
        Snapshot game = in(true, 4, 2);
        game.picture = GmpfRules.pictureNow(4, Set.of(), "dv_dark");
        eq("a game", "blocked_game", note(FeatureId.PICTURE_MODE, "dv_bright", game));
    }

    @Test
    void theColourTemperatureMarksOnlyWhatTheModelLists() {
        eq("D65", "d65", colorTemp(16));
        eq("Colour temp 1", "color_temp_1", colorTemp(17));
        for (int held : new int[] {0, 6, 7, 8, 12, 15}) eq("lumens mode " + held + " marks nothing", "", colorTemp(held));
        ModelTables.use("g0063");
        eq("Colour temp 2 of the RS 20", "color_temp_2", colorTemp(0));
        // Office has the stock label, a failed read hides the row, a failed read of everything keeps it closed
        Snapshot office = in(false, 25, 0);
        office.lumensMode = 12;
        eq("Office label", "panel_ct_3", state(office).placeholder(FeatureId.PICTURE_COLOR_TEMP));
        eq("Performance has none", null, state(in(false, 5, 0)).placeholder(FeatureId.PICTURE_COLOR_TEMP));
        Snapshot failed = in(false, 1, 0);
        failed.lumensMode = null;
        eq("175 failed", true, state(failed).hidden(FeatureId.PICTURE_COLOR_TEMP));
        Snapshot nothing = new Snapshot();
        nothing.failed = true;
        eq("nothing read: the row stays", false, state(nothing).hidden(FeatureId.PICTURE_COLOR_TEMP));
        eq("nothing read: no value", null, state(nothing).get(FeatureId.PICTURE_COLOR_TEMP));
    }

    @Test
    void aMotionLevelOutsideTheListHidesTheRow() {
        Snapshot in = in(false, 1, 0);
        in.put(FeatureId.PICTURE_MEMC, 2);
        eq("medium", "medium", state(in).get(FeatureId.PICTURE_MEMC));
        for (Integer level : new Integer[] {null, -1, 4}) {
            in.put(FeatureId.PICTURE_MEMC, level);
            eq("level " + level + " has no value", null, state(in).get(FeatureId.PICTURE_MEMC));
            eq("level " + level + " hides the row", true, state(in).hidden(FeatureId.PICTURE_MEMC));
        }
    }

    /** 2D, SDR, Standard, no game, every read of the rows present. */
    private static Snapshot in(Boolean game, Integer pm, Integer hdr) {
        Snapshot in = new Snapshot();
        in.gameRuns = game;
        in.pictureMode = pm;
        in.hdr = hdr;
        in.lumensMode = 16;
        in.put(FeatureId.PICTURE_MEMC, 0);
        in.format3d = 1;
        in.to2d = false;
        in.put(FeatureId.PICTURE_NATIVE_FPS, false);
        in.source = Snapshot.HDMI1;
        in.hdmiRate = 6000;
        return in;
    }

    private static String note(FeatureId f, String value, Snapshot in) {
        Note n = blocked(f, value, in);
        return n == null ? null : n.res;
    }

    @Test
    void theRowsOfThePictureSettingsPagesCloseAsOnTheStockPages() {
        eq("the Z9X dapeng tree: picture mode 3.0", PictureSettingsRule.BASIC_AND_PRO, HidlStock.STOCK.picturePages());
        final String G = PictureSettingsRule.NOTE_GAME, AI = PictureSettingsRule.NOTE_AI,
                PERF = PictureSettingsRule.NOTE_PERFORMANCE, AI_B = PictureSettingsRule.NOTE_AI_BASIC,
                PERF_B = PictureSettingsRule.NOTE_PERFORMANCE_BASIC;
        // the rows that asked PanelRules.basicOrPro in 1.0.10, the value of the press (null = a step or a page)
        Object[][] basic = {{FeatureId.PQ_BRIGHTNESS, null}, {FeatureId.PQ_SHARPNESS, null},
                {FeatureId.PICTURE_COLOR_TEMP, "d65"}, {FeatureId.PICTURE_MEMC, "low"}, {FeatureId.PICTURE_RESET, null}};
        Object[][] pro = {{FeatureId.PICTURE_PRO, null}, {FeatureId.PICTURE_AI_CONTRAST, "on"},
                {FeatureId.PICTURE_SUPER_RES, "on"}, {FeatureId.PICTURE_ULTRA120, "off"}};
        // the 1.0.10 basicOrPro cases (game, 666, 620): NONE, GAME, GAME, AI, NONE, NONE, PERFORMANCE, NONE, NONE, NONE;
        // game mode on (TITAN testers 2026-11-19, PictureSettingsRule.GAME_LATENCY): only the rows that add delay keep
        // the game text, the others decide as with the game off (the last two columns)
        Object[][] pins = {{false, 1, 0, null, null}, {true, 1, 0, G, G, null, null}, {true, 10, 0, G, G, AI_B, AI},
                {false, 10, 0, AI_B, AI}, {false, 16, 0, null, null}, {false, 10, 2, null, null}, {false, 5, 0, PERF_B, PERF},
                {false, 5, 2, null, null}, {null, 1, 0, null, null}, {false, null, 0, null, null}};
        for (Object[] p : pins) {
            String what = " game " + p[0] + " 666 " + p[1] + " 620 " + p[2];
            for (Object[] r : basic) {
                Object want = p.length > 5 && !PictureSettingsRule.gameLatency((FeatureId) r[0]) ? p[5] : p[3];
                eq(r[0] + what, want, note((FeatureId) r[0], (String) r[1], in((Boolean) p[0], (Integer) p[1], (Integer) p[2])));
            }
            for (Object[] r : pro) {
                Object want = p.length > 5 && !PictureSettingsRule.gameLatency((FeatureId) r[0]) ? p[6] : p[4];
                eq(r[0] + what, want, note((FeatureId) r[0], (String) r[1], in((Boolean) p[0], (Integer) p[1], (Integer) p[2])));
            }
        }
        // the rows that add delay stay closed in game mode whatever the picture mode, the others are drawn open
        Note memc = locked(FeatureId.PICTURE_MEMC, in(true, 1, 0));
        eq("motion compensation drawn closed in game mode", G, memc == null ? null : memc.res);
        eq("brightness drawn open in game mode", null, locked(FeatureId.PQ_BRIGHTNESS, in(true, 1, 0)));
        Note n = blocked(FeatureId.PQ_BRIGHTNESS, null, in(false, 10, 0));
        eq("the stock plain toast, no row title", true, n != null && n.toast && n.title == null);

        // the closed look (GmpfFeatures.locked): the same page rule and nothing else, nothing read = open
        for (Object[] r : basic) {
            Note l = locked((FeatureId) r[0], in(false, 10, 0));
            eq(r[0] + " drawn closed in AI with the basic text", AI_B, l == null ? null : l.res);
        }
        for (Object[] r : pro) {
            Note l = locked((FeatureId) r[0], in(false, 10, 0));
            eq(r[0] + " drawn closed in AI with the professional text", AI, l == null ? null : l.res);
        }
        for (FeatureId f : new FeatureId[]{FeatureId.PICTURE_MODE, FeatureId.LAMP, FeatureId.PICTURE_RESET_ALL, FeatureId.PICTURE_ASPECT}) {
            eq(f + " drawn open in AI", null, locked(f, in(false, 10, 0)));
        }
        eq("nothing read: drawn open", null, locked(FeatureId.PQ_BRIGHTNESS, null));
        eq("sport: drawn open", null, locked(FeatureId.PQ_BRIGHTNESS, in(false, 9, 0)));

        // the reads each row asks first, as 1.0.10: a missing read of the row answers before the page rule
        Snapshot ai = in(false, 10, 0);
        ai.lumensMode = null;
        eq("colour temperature without 175: silent before the rule", HidlStock.SILENT, blocked(FeatureId.PICTURE_COLOR_TEMP, "d65", ai));
        ai = in(false, 10, 0);
        ai.put(FeatureId.PICTURE_MEMC, null);
        eq("motion compensation without its read: silent before the rule", HidlStock.SILENT, blocked(FeatureId.PICTURE_MEMC, "low", ai));
        for (FeatureId f : new FeatureId[]{FeatureId.PQ_BRIGHTNESS, FeatureId.PICTURE_AI_CONTRAST, FeatureId.PICTURE_SUPER_RES,
                FeatureId.PICTURE_PRO, FeatureId.PICTURE_RESET, FeatureId.PICTURE_ULTRA120}) {
            eq(f + " with no read at all", null, blocked(f, "on", null));
        }
        // the row's own rules come after the page rule
        Snapshot office = in(false, 25, 0);
        eq("colour temperature in Office: its own rule", "rules_not_office", note(FeatureId.PICTURE_COLOR_TEMP, "d65", office));
        Snapshot fps = in(false, 1, 0);
        fps.put(FeatureId.PICTURE_NATIVE_FPS, true);
        eq("motion compensation with the original frame rate", "pro_memc_blocked", note(FeatureId.PICTURE_MEMC, "low", fps));
        fps.pictureMode = 10;
        eq("motion compensation, AI first", AI_B, note(FeatureId.PICTURE_MEMC, "low", fps));
        Snapshot u = in(false, 1, 0);
        u.put(FeatureId.PICTURE_NATIVE_FPS, true);
        eq("Ultra 120 on with the original frame rate", "rules_not_native_fps", note(FeatureId.PICTURE_ULTRA120, "on", u));
        u.pictureMode = 5;
        eq("Ultra 120 on in Performance: the page first", PERF, note(FeatureId.PICTURE_ULTRA120, "on", u));
        // rows off the pages never get the page text
        for (FeatureId f : new FeatureId[]{FeatureId.PICTURE_MODE, FeatureId.PICTURE_RESET_ALL, FeatureId.PICTURE_ASPECT,
                FeatureId.HDMI_EDID}) {
            String r = note(f, null, in(true, 10, 0));
            eq(f + " is not refused with a page text", false, r != null && r.startsWith("lumen_m_ps_"));
        }
    }
}
