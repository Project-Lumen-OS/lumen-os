// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureKind;
import org.lumen.menu.Known;
import org.lumen.menu.MenuProfile;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.projector.picture.ModelTables;
import org.lumen.projector.picture.PictureModes;
import org.lumen.projector.geometry.Placement;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The menu rules of the Play 6 against its finished menu:
 *  - every option of the menu (and every pending token) has a vendor value, one per token;
 *  - every feature of the menu is implemented, eye protection only with the reader of its events;
 *  - in every picture mode, input, IGmpf2 and game state a row is there exactly where the stock tree has it, a shown value
 *    row has its value, a hidden one never, and a write is let through exactly where its row is shown (but for the picture
 *    mode in Game, which is named and locked); the stock refusals before a press and the stock questions;
 *  - ranges, projection and aspect ratio.
 */
public final class Play6MenuGatesTest {
    private final MenuProfile p = ModelTables.menu("g0058");

    @BeforeEach
    void thePlay6() { ModelTables.use("g0058"); }

    private static void check(boolean ok, String what) { assertWithMessage(what).that(ok).isTrue(); }

    private static final String[] PQ = {"brightness", "contrast", "saturation", "sharpness"};
    /** Features whose value depends on the mode / input (refusal must follow the state). */
    private static final FeatureId[] GATED = {FeatureId.PICTURE_MODE, FeatureId.PICTURE_COLOR_TEMP, FeatureId.PICTURE_MEMC,
            FeatureId.PICTURE_DYNAMIC_CONTRAST, FeatureId.HDMI_RANGE, FeatureId.HDMI_EDID, FeatureId.PICTURE_ASPECT,
            FeatureId.GAME_MODE, FeatureId.FOCUS_SMART, FeatureId.PICTURE_NOISE, FeatureId.PICTURE_GAMMA_INDEX, FeatureId.PICTURE_LOCAL_CONTRAST,
            FeatureId.PICTURE_KEEP_CONTRAST, FeatureId.PICTURE_HDR_AUTO, FeatureId.PICTURE_STYLE};

    /** The values of the vendor calls (IGmpf 635, 660, 665, 61; IGmpf2 33 through GameMode). */
    @Test
    void theTablesSendTheValuesOfTheVendor() {
        Object[][] want = {{Play6MenuGates.EDID, "compat", 1, "enhanced", 2}, {Play6MenuGates.ASPECT, "auto", 2, "r4_3", 0, "r16_9", 1, "original", 4},
                {Play6MenuGates.HDMI_RANGE, "auto", 0, "full", 1, "limited", 2},
                {Play6MenuGates.SOUND_MODE, "ai", 3, "music", 2, "movie", 1, "karaoke", 4, "sports", 12, "standard", 20},
                {Play6MenuGates.GAME_MODE, "off", 0, "on", 1, "auto", 2},
                {Play6MenuGates.NOISE, "off", 0, "low", 1, "medium", 2, "high", 3, "auto", 4},
                {Play6MenuGates.LOCAL_CONTRAST, "off", 0, "low", 1, "medium", 2, "high", 3},
                {Play6MenuGates.GAMMA, "g1_8", 0, "g1_9", 1, "g2_0", 2, "g2_1", 3, "g2_2", 4, "g2_3", 5, "g2_4", 6, "g2_5", 7, "g2_6", 8},
                {Play6MenuGates.STYLE, "standard", 0, "movie", 16, "office", 12, "custom", 6}};
        for (Object[] w : want) {
            Play6MenuGates.Table t = (Play6MenuGates.Table) w[0];
            check(t.tokens.length == (w.length - 1) / 2, "options " + Arrays.toString(t.tokens));
            for (int i = 1; i < w.length; i += 2) check(w[i + 1].equals(t.wire((String) w[i])), w[i] + " = " + t.wire((String) w[i]));
        }
        check(PictureModes.model().wire(FeatureId.PICTURE_COLOR_TEMP, "custom") == Play6MenuGates.CT_CUSTOM, "colour temperature custom wire");
        check(Play6MenuGates.custom(PictureModes.model().wire(FeatureId.PICTURE_MODE, "custom")), "picture custom wire");
    }

    // ------------------------------------------------------------------ tokens

    private static Play6MenuGates.Table table(FeatureId feature) {
        switch (feature) {
            case PICTURE_MEMC: return Play6MenuGates.MEMC;
            case HDMI_RANGE: return Play6MenuGates.HDMI_RANGE;
            case HDMI_EDID: return Play6MenuGates.EDID;
            case PICTURE_ASPECT: return Play6MenuGates.ASPECT;
            case SOUND_MODE: return Play6MenuGates.SOUND_MODE;
            case GAME_MODE: return Play6MenuGates.GAME_MODE;
            case PICTURE_NOISE: return Play6MenuGates.NOISE;
            case PICTURE_LOCAL_CONTRAST: return Play6MenuGates.LOCAL_CONTRAST;
            case PICTURE_GAMMA_INDEX: return Play6MenuGates.GAMMA;
            case PICTURE_STYLE: return Play6MenuGates.STYLE;
            default: return null;
        }
    }

    /** True when the adapter can write {@code token} of {@code feature}. */
    private static boolean writable(FeatureId feature, String token) {
        Play6MenuGates.Table t = table(feature);
        if (t != null) return t.wire(token) != null;
        switch (feature) {
            case PICTURE_MODE:
            case PICTURE_COLOR_TEMP: return PictureModes.model().wire(feature, token) != null;
            case SOUND_OUTPUT:
            case SOUND_FORMAT: return true;                     // lumen-audio SoundOutput takes every kind and format, no wire
            case PROJECTION_MODE: return Placement.of(token) != null;
            case EYE: return "on".equals(token) || "off".equals(token);
            default: return false;
        }
    }

    @Test
    void everyOptionOfTheMenuHasAValue() {
        for (FeatureId f : p.features()) {
            if (f.kind != FeatureKind.CHOICE || f.own()) continue;   // module settings: the menu writes them
            List<String> opts = p.options(f);
            check(!opts.isEmpty(), f + ": options");
            for (String o : opts) check(writable(f, o), f + ": the adapter has no wire for option " + o);
        }
        for (String pend : p.pending()) {
            int c = pend.indexOf(':');
            if (c < 0) continue;
            FeatureId pf = FeatureId.of(pend.substring(0, c));
            check(pf != null && writable(pf, pend.substring(c + 1)), "pending " + pend + ": no wire");
        }
        for (Play6MenuGates.Table t : new Play6MenuGates.Table[] {Play6MenuGates.MEMC, Play6MenuGates.HDMI_RANGE, Play6MenuGates.EDID, Play6MenuGates.ASPECT,
                Play6MenuGates.SOUND_MODE, Play6MenuGates.GAME_MODE, Play6MenuGates.NOISE, Play6MenuGates.LOCAL_CONTRAST, Play6MenuGates.GAMMA,
                Play6MenuGates.STYLE}) {
            check(new LinkedHashSet<>(Arrays.asList(t.tokens)).size() == t.tokens.length, "table tokens unique " + Arrays.toString(t.tokens));
            Set<Integer> w = new LinkedHashSet<>();
            for (int x : t.wires) w.add(x);
            check(w.size() == t.wires.length, "table wires unique " + Arrays.toString(t.wires));
            for (int i = 0; i < t.tokens.length; i++) {
                check(t.token(t.wires[i]).equals(t.tokens[i]), "table round trip " + t.tokens[i]);
            }
            check(t.wire("nope") == null && t.token(-77) == null && t.token(null) == null && t.wire(null) == null,
                    "table refuses unknown " + Arrays.toString(t.tokens));
        }
        // aspect: Original only where it changes the picture
        Play6MenuGates.Read r = read(1, 1, true, 0);
        r.hdmiInfo = new int[] {1920, 1080};
        check(Arrays.asList("auto", "r4_3", "r16_9").equals(state(r).options(FeatureId.PICTURE_ASPECT)), "no Original for a full panel signal");
        r.hdmiInfo = new int[] {1280, 720};
        check(state(r).options(FeatureId.PICTURE_ASPECT) == null, "Original for a smaller signal");
        for (String o : Arrays.asList("auto", "r4_3", "r16_9")) check(p.options(FeatureId.PICTURE_ASPECT).contains(o), "aspect subset of the profile " + o);
        check(!p.options(FeatureId.SOUND_OUTPUT).contains("wired"), "no wired headphone output on the Play 6");
    }

    // ------------------------------------------------------------------ presence

    @Test
    void everyFeatureOfTheMenuIsImplemented() {
        Set<FeatureId> on = Play6MenuGates.implemented();
        check(on.contains(FeatureId.EYE), "eye implemented (its row only where available)");
        for (boolean eye : new boolean[] {false, true}) for (boolean bat : new boolean[] {false, true}) {
            String at = " [eye " + eye + " battery " + bat + "]";
            check(Play6MenuGates.available(FeatureId.EYE, eye, bat) == eye, "eye only with the NUI reader" + at);
            check(Play6MenuGates.available(FeatureId.LAMP_ECO, eye, bat) == bat, "power saving only on the battery model" + at);
            for (FeatureId f : on) {
                if (f == FeatureId.EYE || f == FeatureId.LAMP_ECO) continue;
                check(Play6MenuGates.available(f, eye, bat), f + " available everywhere" + at);
            }
        }
        for (FeatureId f : p.features()) {
            if (!f.own()) check(on.contains(f), f + ": in the profile, not implemented");
        }
        Set<String> pend = new LinkedHashSet<>();
        for (String x : p.pending()) pend.add(x.contains(":") ? x.substring(0, x.indexOf(':')) : x);
        for (String f : pend) check(on.contains(FeatureId.of(f)), "pending " + f + ": not implemented");
        for (FeatureId f : on) {
            check(p.features().contains(f) || pend.contains(f.id), f + ": implemented, but not in the profile");
        }
        // absent on the Play 6 (no optical zoom, Boost, obstacle avoidance, curtain, ALLM, game menu)
        for (FeatureId f : new FeatureId[] {FeatureId.ZOOM, FeatureId.BOOST}) {
            check(!on.contains(f) && !p.features().contains(f), f + ": the Play 6 has none");
        }
    }

    // ------------------------------------------------------------------ rule

    private static Play6MenuGates.Read read(Integer pm, Integer src, boolean g2, int game) {
        Play6MenuGates.Read r = new Play6MenuGates.Read();
        r.pictureMode = pm;
        r.source = src;
        r.gmpf2 = g2;
        r.gameMode = game;
        r.lamp = 7;
        r.eco = false;
        r.soundEffect = 3;
        r.putMode = 0;
        r.autoReverse = false;
        r.eye = true;
        r.powerOnAk = true;
        r.moveAk = false;
        r.smartAf = true;
        r.memc = 2;
        r.colorTemp = 1;
        r.dynContrast = true;
        for (int i = 0; i < 4; i++) r.pq[i] = 50;
        r.aspect = 2;
        r.hdmiInfo = new int[] {1920, 1080};
        r.hdmiRange = 0;
        r.edid = 2;
        r.earc = false;
        r.noise = 2;
        r.gamma = 4;
        r.localContrast = 1;
        r.style = 6;
        r.hdrAuto = true;
        r.rgb = new int[] {5, 6, 7, 0};
        Arrays.fill(r.wb, 50);
        return r;
    }

    private static MenuState state(Play6MenuGates.Read r) { return Play6MenuGates.state(r, name -> name, Set.of()); }

    /** The row of {@code f} is on screen: not hidden. */
    private static boolean shown(MenuState s, FeatureId f) { return !s.hidden(f); }

    @Test
    void aRowIsThereExactlyWhereTheStockTreeHasIt() {
        List<Integer> modes = new ArrayList<>();
        modes.add(null);
        for (int i = 0; i <= 30; i++) modes.add(i);
        Integer[] sources = {null, 0, 1, 2};
        int combos = 0;
        for (Integer pm : modes) for (Integer src : sources) for (boolean g2 : new boolean[] {false, true})
            for (int game = -1; game <= 2; game++) for (Boolean eq : new Boolean[] {null, false, true}) {
                combos++;
                Play6MenuGates.Read r = read(pm, src, g2, game);
                r.eqOk = eq;
                MenuState s = state(r);
                String at = " [pm " + pm + " src " + src + " g2 " + g2 + " game " + game + " eq " + eq + "]";
                boolean custom = pm != null && pm == 3;
                boolean memc = pm != null && (pm == 1 || pm == 7 || pm == 3);
                boolean hdmi = src != null && src == 1;
                boolean ai = pm != null && pm >= 10 && pm <= 17, inGame = pm != null && pm == 4;
                boolean knownMode = pm != null && (ai || pm == 1 || pm == 9 || pm == 7 || pm == 3 || pm == 25 || pm == 5);
                for (String it : PQ) check(shown(s, FeatureId.pq(it)) == custom, "pq " + it + " only in Custom" + at);
                check(shown(s, FeatureId.PICTURE_COLOR_TEMP) == custom, "colour temperature only in Custom" + at);
                check(shown(s, FeatureId.PICTURE_DYNAMIC_CONTRAST) == (custom && g2), "dynamic contrast: Custom and IGmpf2" + at);
                check(shown(s, FeatureId.PICTURE_RESET) == custom, "picture reset only in Custom" + at);
                check(shown(s, FeatureId.PICTURE_MEMC) == memc, "motion compensation: Movie, TV, Custom" + at);
                check(shown(s, FeatureId.PICTURE_MODE) == (pm != null), "picture mode: there as soon as it was read" + at);
                for (FeatureId f : new FeatureId[] {FeatureId.PICTURE_NOISE, FeatureId.PICTURE_STYLE, FeatureId.PICTURE_LIGHT_RED, FeatureId.PICTURE_LIGHT_RESET}) {
                    check(shown(s, f) == custom, f + " only in Custom" + at);
                }
                check(shown(s, FeatureId.PICTURE_GAMMA_INDEX) == (custom && g2), "gamma: Custom and IGmpf2" + at);
                check(shown(s, FeatureId.PICTURE_LOCAL_CONTRAST) == memc, "local contrast: Movie, TV, Custom" + at);
                check(shown(s, FeatureId.PICTURE_HDR_AUTO) == Play6MenuGates.hdrMode(pm), "HDR: the modes of the stock" + at);
                check(shown(s, FeatureId.PICTURE_KEEP_CONTRAST) == (pm != null && !inGame), "Same contrast: every mode but Game" + at);
                check(s.hidden(FeatureId.PICTURE_WB), "white balance waits for the colour temperature Custom" + at);
                ProjectorFeatures.Note pro = Play6MenuGates.blocked(FeatureId.PICTURE_PRO, null, r);
                check(inGame ? pro != null && "p6_pic_game_hint".equals(pro.res) : pro == null, "the professional page is closed only in Game" + at);
                check("game".equals(s.get(FeatureId.PICTURE_MODE)) == inGame, "the game picture is named Game" + at);
                check("other".equals(s.get(FeatureId.PICTURE_MODE)) == (pm != null && !knownMode && !inGame), "a mode nobody lists is Other" + at);
                check(("p6_pic_game_hint".equals(s.note(MenuSpec.PICTURE))) == inGame, "Game: the stock hint on the picture page" + at);
                if (ai) check("ai".equals(s.get(FeatureId.PICTURE_MODE)), "AI scene sub-mode shown as AI" + at);
                check(shown(s, FeatureId.HDMI_RANGE) == hdmi && shown(s, FeatureId.HDMI_EDID) == hdmi && shown(s, FeatureId.PICTURE_ASPECT) == hdmi,
                        "HDMI rows only on the HDMI input" + at);
                check(shown(s, FeatureId.GAME_MODE) == (hdmi && g2 && game >= 0), "game mode: HDMI, IGmpf2, read" + at);
                check(shown(s, FeatureId.FOCUS_SMART) == g2, "smart focus only with IGmpf2" + at);
                check(shown(s, FeatureId.SOUND_EQ) == !Boolean.FALSE.equals(eq), "equalizer entry hidden while it cannot work" + at);
                // always there (no mode rule)
                for (FeatureId f : new FeatureId[] {FeatureId.EYE, FeatureId.LAMP, FeatureId.SOUND_MODE, FeatureId.SOUND_EARC,
                        FeatureId.PROJECTION_MODE, FeatureId.PROJECTION_REAR, FeatureId.KEYSTONE_REALTIME, FeatureId.KEYSTONE_ON_POWER,
                        FeatureId.LAMP_ECO}) {
                    check(shown(s, f) && s.has(f), f + " always shown with its value" + at);
                }
                // a shown value row has its value, a hidden one has none (never a value of another mode)
                List<FeatureId> rows = new ArrayList<>(Arrays.asList(Play6MenuGates.VALUE_ROWS));
                for (String it : PQ) rows.add(FeatureId.pq(it));
                for (FeatureId f : rows) check(s.has(f) != s.hidden(f), f + (s.has(f) ? ": a value on a hidden row" : ": a shown row without a value") + at);
                // a write is let through exactly where its row is shown
                for (FeatureId f : GATED) {
                    boolean let = Play6MenuGates.refusal(f, r) == null;
                    check(let == (shown(s, f) && !(inGame && f == FeatureId.PICTURE_MODE)), "write " + f + (let ? " let through, row hidden" : " refused, row shown") + at);
                }
                for (String it : PQ) {
                    check((Play6MenuGates.refusal(FeatureId.pq(it), r) == null) == custom, "write pq " + it + at);
                }
                check((Play6MenuGates.refusal(FeatureId.PICTURE_RESET, r) == null) == custom, "picture reset write only in Custom" + at);
                if (inGame) check("p6_pic_game_hint".equals(Play6MenuGates.refusal(FeatureId.PICTURE_MODE, r)), "Game: the stock hint" + at);
                ProjectorFeatures.Note list = Play6MenuGates.blocked(FeatureId.PICTURE_MODE, null, r);
                check(inGame ? list != null && "p6_pic_game_hint".equals(list.res) : list == null, "the list of modes is closed only in Game" + at);
                if (!hdmi) {
                    for (FeatureId f : new FeatureId[] {FeatureId.HDMI_RANGE, FeatureId.HDMI_EDID, FeatureId.PICTURE_ASPECT, FeatureId.GAME_MODE}) {
                        check("panel_game_hdmi_only".equals(Play6MenuGates.refusal(f, r)), f + ": HDMI note" + at);
                    }
                }
                // the stock refusals before a press
                ProjectorFeatures.Note gp = Play6MenuGates.gamePage(r);
                check(hdmi ? gp == null : gp != null && "panel_game_hdmi_only".equals(gp.res), "game page off HDMI: the stock note" + at);
                ProjectorFeatures.Note pmn = Play6MenuGates.blocked(FeatureId.PICTURE_MODE, "movie", r);
                check(pm != null && pm == 4 ? pmn != null && "p6_pic_game_hint".equals(pmn.res)
                        : (pmn == null) == (Play6MenuGates.refusal(FeatureId.PICTURE_MODE, r) == null
                        || Play6MenuGates.refusal(FeatureId.PICTURE_MODE, r).isEmpty()), "picture mode press" + at);
                for (FeatureId f : GATED) {
                    String no = Play6MenuGates.refusal(f, r);
                    ProjectorFeatures.Note n = Play6MenuGates.blocked(f, "x", r);
                    if (no != null && !no.isEmpty()) check(n != null && no.equals(n.res), f + ": blocked shows the refusal note" + at);
                    if (no == null) check(n == null, f + ": blocked although allowed" + at);
                }
            }
        check(combos == 32 * 4 * 2 * 4 * 3, "every combination walked");
        check(state(null).asMap().isEmpty() && state(null).hiddenSet().isEmpty(), "no read: no values, nothing hidden (not ready)");
        check(Play6MenuGates.gamePage(null) == null, "no read: no refusal (the menu's not ready path)");
        // nothing read in a read: no value, every value row hidden (its getter failed)
        Play6MenuGates.Read empty = new Play6MenuGates.Read();
        MenuState e = state(empty);
        for (FeatureId f : Play6MenuGates.VALUE_ROWS) check(!e.has(f) && e.hidden(f), f + ": shown without a value");
        check(Play6MenuGates.refusal(FeatureId.PICTURE_MODE, empty) != null, "picture mode write without a read");
    }

    /** The row used to vanish then, and the user looked for it in vain. */
    @Test
    void aGetterThatFailsAfterItHasAnsweredKeepsItsRow() {
        Set<String> answered = state(read(3, 1, true, 0)).asMap().keySet();
        MenuState now = Play6MenuGates.state(new Play6MenuGates.Read(), name -> name, answered);
        for (FeatureId f : new FeatureId[] {FeatureId.KEYSTONE_REALTIME, FeatureId.LAMP, FeatureId.SOUND_MODE, FeatureId.PROJECTION_MODE, FeatureId.SETTINGS_TEMPERATURE}) {
            check(now.known(f) == Known.FAILED, f + ": " + now.known(f));
        }
        for (FeatureId f : new FeatureId[] {FeatureId.PICTURE_MEMC, FeatureId.HDMI_EDID, FeatureId.PQ_CONTRAST}) check(now.hidden(f), f + ": nobody knows whether it is there");
        Play6MenuGates.Read custom = read(3, 1, true, 0);
        custom.memc = custom.noise = custom.edid = custom.pq[1] = null;
        now = Play6MenuGates.state(custom, name -> name, answered);
        for (FeatureId f : new FeatureId[] {FeatureId.PICTURE_MEMC, FeatureId.PICTURE_NOISE, FeatureId.HDMI_EDID, FeatureId.PQ_CONTRAST}) check(now.known(f) == Known.FAILED, f + ": " + now.known(f));
        Play6MenuGates.Read elsewhere = read(1, 0, true, 0);
        elsewhere.noise = elsewhere.edid = null;
        now = Play6MenuGates.state(elsewhere, name -> name, answered);
        for (FeatureId f : new FeatureId[] {FeatureId.PICTURE_NOISE, FeatureId.HDMI_EDID, FeatureId.PQ_CONTRAST}) check(now.hidden(f), f + ": of another mode or input");
    }

    @Test
    void theWhiteBalanceBelongsToTheColourTemperatureCustom() {
        for (int temperature = 0; temperature <= 3; temperature++) for (int mode : new int[] {1, 3}) {
            Play6MenuGates.Read r = read(mode, 1, true, 0);
            r.colorTemp = temperature;
            r.wb[1] = null;
            MenuState s = state(r);
            boolean there = mode == 3 && temperature == 3;
            check(s.hidden(FeatureId.PICTURE_WB) == !there, "the page, colour temperature " + temperature + " mode " + mode);
            check(s.hidden(FeatureId.PICTURE_WB2_RED_GAIN) == !there, "red gain, colour temperature " + temperature + " mode " + mode);
            check((Play6MenuGates.refusal(FeatureId.PICTURE_WB2_RED_GAIN, r) == null) == there, "write, colour temperature " + temperature + " mode " + mode);
            check(s.hidden(FeatureId.PICTURE_WB2_GREEN_GAIN), "a gain that was not read");
        }
    }

    @Test
    void theLightOfAColourBelongsToTheStyleCustom() {
        for (int[] rgb : new int[][] {{5, 6, 7, 0}, {0, 6, 7, 0}, {5, 11, 7, 0}, {5, 6}, null}) for (int style : new int[] {0, 6, 16}) {
            Play6MenuGates.Read r = read(3, 1, true, 0);
            r.style = style;
            r.rgb = rgb;
            boolean there = style == 6 && rgb != null && rgb.length == 4 && rgb[0] == 5 && rgb[1] == 6;
            MenuState s = state(r);
            for (FeatureId f : Play6MenuGates.LIGHTS) check(s.has(f) == there && s.hidden(f) == !there, f + " style " + style + " " + Arrays.toString(rgb));
            check(s.hidden(FeatureId.PICTURE_LIGHT_RESET) == !there, "the reset, style " + style);
            check((Play6MenuGates.refusal(FeatureId.PICTURE_LIGHT_GREEN, r) == null) == there, "write, style " + style);
        }
        Play6MenuGates.Read r = read(3, 1, true, 0);
        r.style = 7;
        check("".equals(state(r).get(FeatureId.PICTURE_STYLE)), "a style without a name leaves the list open");
    }

    // ------------------------------------------------------------------ ranges

    /** A slider has no place for it. A list stays open with nothing marked, so that the user can choose. */
    @Test
    void aValueOutsideTheStockListIsNoOption() {
        for (int v = -2; v <= 12; v++) {
            Play6MenuGates.Read r = read(3, 1, true, 0);
            r.lamp = v;
            MenuState s = state(r);
            check(s.has(FeatureId.LAMP) == (v >= 1 && v <= 10) && s.hidden(FeatureId.LAMP) == !(v >= 1 && v <= 10), "lamp " + v);
            check(Play6MenuGates.lampValue(v) == (v >= 1 && v <= 10), "lamp write " + v);
        }
        for (int v : new int[] {-1, 0, 100, 101}) {
            Play6MenuGates.Read r = read(3, 1, true, 0);
            r.pq[0] = v;
            MenuState s = state(r);
            boolean ok = v >= 0 && v <= 100;
            check(s.has(FeatureId.PQ_BRIGHTNESS) == ok && s.hidden(FeatureId.PQ_BRIGHTNESS) == !ok, "pq " + v);
        }
        Play6MenuGates.Read r = read(3, 1, true, 0);
        r.memc = 9;
        r.colorTemp = 8;
        r.soundEffect = 99;
        r.hdmiRange = 5;
        r.edid = 0;
        MenuState s = state(r);
        for (FeatureId f : new FeatureId[] {FeatureId.PICTURE_MEMC, FeatureId.PICTURE_COLOR_TEMP, FeatureId.SOUND_MODE, FeatureId.HDMI_RANGE,
                FeatureId.HDMI_EDID}) {
            check("".equals(s.get(f)) && !s.hidden(f), f + ": a value outside the stock list");
        }
        for (int m = 0; m <= 30; m++) {
            boolean hdr = m == 10 || m == 1 || m == 9 || m == 7 || m == 3 || m == 25 || (m >= 10 && m <= 17);
            check(Play6MenuGates.hdrMode(m) == hdr, "HDR in mode " + m);
        }
        check(!Play6MenuGates.hdrMode(null) && !Play6MenuGates.memcMode(null) && !Play6MenuGates.custom(null), "no mode: no rows");
    }

    // ------------------------------------------------------------------ power saving

    /** Every platform file of its settings app refuses Performance then, before it asks about the heat. */
    @Test
    void powerSavingKeepsPerformanceAway() {
        for (Boolean eco : new Boolean[] {true, false, null}) {
            Play6MenuGates.Read r = read(1, 0, true, 0);
            r.eco = eco;
            ProjectorFeatures.Note no = Play6MenuGates.blocked(FeatureId.PICTURE_MODE, "performance", r);
            check(Boolean.TRUE.equals(eco) ? no != null && "eco_blocks_performance".equals(no.res) && "@panel_pm_performance".equals(no.title) : no == null, "Performance, power saving " + eco);
            for (String v : new String[] {null, "ai", "movie", "sport", "tv", "custom", "office"}) check(Play6MenuGates.blocked(FeatureId.PICTURE_MODE, v, r) == null, v + ", power saving " + eco);
        }
    }

    // ------------------------------------------------------------------ projection

    @Test
    void rearProjectionFollowsThePutMode() {
        for (int pmode = 0; pmode <= 3; pmode++) {
            Play6MenuGates.Read r = read(1, 0, true, 0);
            r.putMode = pmode;
            check("on".equals(state(r).get(FeatureId.PROJECTION_REAR)) == (pmode >= 2), "rear value " + pmode);
        }
        Play6MenuGates.Read r = read(1, 0, true, 0);
        r.putMode = 9;
        check(!state(r).has(FeatureId.PROJECTION_REAR) && state(r).hidden(FeatureId.PROJECTION_REAR), "rear without a put mode");
    }

    // ------------------------------------------------------------------ aspect

    @Test
    void originalIsOfferedOnlyWhereItChangesThePicture() {
        int[] small = {1280, 720}, full = {1920, 1080}, tiny = {320, 240};
        check(Play6MenuGates.originalFits(small) && !Play6MenuGates.originalFits(full) && !Play6MenuGates.originalFits(tiny)
                && !Play6MenuGates.originalFits(null), "original fits only a smaller signal");
        check("original".equals(Play6MenuGates.aspectToken(Play6MenuGates.ASPECT_POINT, true)), "point to point as Original");
        check("auto".equals(Play6MenuGates.aspectToken(Play6MenuGates.ASPECT_ORIGINAL, false)), "Original as Auto where it does not fit");
        check("original".equals(Play6MenuGates.aspectToken(Play6MenuGates.ASPECT_ORIGINAL, true)), "Original where it fits");
        check("r4_3".equals(Play6MenuGates.aspectToken(0, false)) && "r16_9".equals(Play6MenuGates.aspectToken(1, false))
                && "auto".equals(Play6MenuGates.aspectToken(2, false)), "aspect tokens");
        check("".equals(Play6MenuGates.aspectToken(9, true)) && Play6MenuGates.aspectToken(null, true) == null, "no shape that the stock names, and none that was read");
    }

    // ------------------------------------------------------------------ the stock questions

    private static void asks(String what, ProjectorFeatures.Confirm c, String title, String msg, String ok) {
        check(c != null && title.equals(c.title) && msg.equals(c.message) && ok.equals(c.ok), what + ": " + c);
    }

    @Test
    void theStockQuestions() {
        Play6MenuGates.Read r = read(1, 1, true, 0);
        asks("keystone restore", Play6MenuGates.confirm(FeatureId.KEYSTONE_RESTORE, null, null, false, false),
                "panel_reset_keystone", "panel_reset_keystone_msg", "panel_reset");
        asks("picture reset", Play6MenuGates.confirm(FeatureId.PICTURE_RESET, null, r, false, false),
                "panel_picture_reset", "p6_pic_reset_msg", "panel_reset");
        asks("Performance", Play6MenuGates.confirm(FeatureId.PICTURE_MODE, "performance", r, false, false),
                "panel_pm_performance", "panel_pm_performance_msg", "panel_switch");
        check(Play6MenuGates.confirm(FeatureId.PICTURE_MODE, "sport", r, false, false) == null, "another mode: no question");
        r.pictureMode = 5;
        check(Play6MenuGates.confirm(FeatureId.PICTURE_MODE, "performance", r, false, false) == null, "Performance already: no question");
        // HDMI mode
        r = read(1, 1, true, 0);
        r.edid = Play6MenuGates.EDID_20;
        asks("HDMI mode", Play6MenuGates.confirm(FeatureId.HDMI_EDID, "compat", r, false, false), "hdmi_mode", "hdmi_mode_note", "panel_switch");
        check(Play6MenuGates.confirm(FeatureId.HDMI_EDID, "enhanced", r, false, false) == null, "same HDMI mode: no question");
        // power saving: the first time each way
        r.eco = false;
        asks("power saving on", Play6MenuGates.confirm(FeatureId.LAMP_ECO, "on", r, false, false),
                "eco_on_title", "eco_on_msg", "eco_turn_on");
        check(Play6MenuGates.confirm(FeatureId.LAMP_ECO, "on", r, true, false) == null, "power saving on asked once");
        r.eco = true;
        asks("power saving off", Play6MenuGates.confirm(FeatureId.LAMP_ECO, "off", r, true, false),
                "eco_off_title", "eco_off_msg", "eco_turn_off");
        check(Play6MenuGates.confirm(FeatureId.LAMP_ECO, "off", r, true, true) == null, "power saving off asked once");
        // nothing else asks
        for (FeatureId f : new FeatureId[] {FeatureId.LAMP, FeatureId.SOUND_MODE, FeatureId.PICTURE_MEMC, FeatureId.HDMI_RANGE, FeatureId.GAME_MODE,
                FeatureId.EYE, FeatureId.FOCUS_AF_NOW, FeatureId.KEYSTONE_AK_NOW}) {
            check(Play6MenuGates.confirm(f, "on", r, false, false) == null, f + ": no stock question");
        }
    }
}
