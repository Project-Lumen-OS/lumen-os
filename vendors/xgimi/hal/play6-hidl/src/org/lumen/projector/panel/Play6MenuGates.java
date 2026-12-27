// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.menu.HdrFormat;
import org.lumen.menu.TemperatureText;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.menu.PictureNow;
import org.lumen.menu.ProjectorFeatures.Confirm;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.projector.game.GameState;
import org.lumen.projector.geometry.Placement;
import org.lumen.projector.picture.PictureModes;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Play 6 (dragon_healthy): the plain-Java rules of the Play 6 adapter of the shared projector menu
 * (apps/core/lumen-menu, profile devices/g0058/menu.json). No Android and no HAL here, so host tests (test/menu) check every
 * table and gate: the profile's option tokens to the Play 6 HIDL wire values (IGmpf / IGmpf2 by name), which values the menu may show in the current picture mode and input (the
 * rules of the stock dayao tree), and which screens a device screen returns to.
 *
 * Lumen rule on the Play 6: a row the current mode or input does not have is never shown (MenuState.hide, never a
 * disabled row, never a value of another mode), a row whose getter failed neither, and a write to it is refused
 * without any call. The v3 hooks of the module come from here too: the stock refusals before
 * a press (blocked), the stock questions (confirm) and what this unit has (available).
 */
public final class Play6MenuGates {
    private Play6MenuGates() {}

    // ------------------------------------------------------------------ wire values (Play6Gmpf, test/menu checks them)

    /**
     * IGmpf 666 picture modes that the stock dayao tree has a rule for. Their names, and the values that go out, are the
     * model's table (picture/PictureModes).
     */
    private static final int PM_MOVIE = 1, PM_SPORT = 9, PM_TV = 7, PM_CUSTOM = 3, PM_OFFICE = 25, PM_PERFORMANCE = 5;
    /** IGmpf 696 current source: the one HDMI port. */
    public static final int SOURCE_HDMI1 = 1;
    /** IGmpf 664 / 665 aspect ratio; 3 (point to point) is a read-only value shown as Original. */
    static final int ASPECT_4_3 = 0, ASPECT_16_9 = 1, ASPECT_AUTO = 2, ASPECT_POINT = 3, ASPECT_ORIGINAL = 4;
    /** IGmpf 661 / 660 EDID version. */
    static final int EDID_14 = 1, EDID_20 = 2;
    /** IGmpf 172 / 173 put mode. */
    /** IGmpf 684 / 685: cool 0, standard 1, warm 2, custom 3. */
    static final int CT_CUSTOM = 3;
    /** IGmpf 174 / 175: the picture style whose light is set per colour. */
    private static final int STYLE_CUSTOM = 6;
    /** IGmpf 178 / 179: the light levels of the three colours. */
    static final int COLOR_MIN = 1, COLOR_MAX = 10;

    // ------------------------------------------------------------------ token tables

    /** One option list of the profile: token i has wire value wires[i]. */
    static final class Table {
        final String[] tokens;
        final int[] wires;

        Table(String[] tokens, int[] wires) {
            if (tokens.length != wires.length) throw new IllegalArgumentException("table size");
            this.tokens = tokens;
            this.wires = wires;
        }

        /** The token of a wire value, or null for one outside of the stock list. */
        String token(Integer wire) {
            if (wire == null) return null;
            for (int i = 0; i < wires.length; i++) if (wires[i] == wire) return tokens[i];
            return null;
        }

        /** What the row says: null for a value that was not read, "" for one outside of the stock list, which keeps the list open with nothing marked. */
        String word(Integer wire) { return wire == null ? null : named(token(wire)); }

        /** The wire value of a token, or null (not an option of this list). */
        Integer wire(String token) {
            if (token == null) return null;
            for (int i = 0; i < tokens.length; i++) if (tokens[i].equals(token)) return wires[i];
            return null;
        }
    }

    /** IGmpf 669 motion compensation. */
    static final Table MEMC = new Table(new String[]{"off", "low", "medium", "high"}, new int[]{0, 1, 2, 3});
    /** IGmpf 635 HDMI colour range. */
    static final Table HDMI_RANGE = new Table(new String[]{"auto", "full", "limited"}, new int[]{0, 1, 2});
    /** IGmpf 660 HDMI mode: compatible = HDMI 1.4, enhanced = HDMI 2.0. */
    static final Table EDID = new Table(new String[]{"compat", "enhanced"}, new int[]{EDID_14, EDID_20});
    /** IGmpf 665 aspect ratio in the stock order (image_ratio_auto, _4_3, _16_9, _none). */
    static final Table ASPECT = new Table(new String[]{"auto", "r4_3", "r16_9", "original"},
            new int[]{ASPECT_AUTO, ASPECT_4_3, ASPECT_16_9, ASPECT_ORIGINAL});
    /** IGmpf 61 sound modes (stock sound_effect order). */
    static final Table SOUND_MODE = new Table(new String[]{"ai", "music", "movie", "karaoke", "sports", "standard"},
            new int[]{3, 2, 1, 4, 12, 20});
    /** IGmpf 671 noise reduction and 655 local contrast. */
    static final Table NOISE = new Table(new String[]{"off", "low", "medium", "high", "auto"}, new int[]{0, 1, 2, 3, 4});
    static final Table LOCAL_CONTRAST = new Table(new String[]{"off", "low", "medium", "high"}, new int[]{0, 1, 2, 3});
    /** IGmpf2 229: a gamma of 1.8 to 2.6. */
    static final Table GAMMA = new Table(new String[]{"g1_8", "g1_9", "g2_0", "g2_1", "g2_2", "g2_3", "g2_4", "g2_5", "g2_6"},
            new int[]{0, 1, 2, 3, 4, 5, 6, 7, 8});
    /** IGmpf 174 picture style (stock color_style_*): Standard, Movie D65, Office, Custom. */
    static final Table STYLE = new Table(new String[]{"standard", "movie", "office", "custom"}, new int[]{0, 16, 12, STYLE_CUSTOM});
    /** The white balance of the colour temperature Custom, red, green and blue: IGmpf 683 681 679, then the offsets 677 675 673. */
    static final List<FeatureId> GAINS = Collections.unmodifiableList(Arrays.asList(FeatureId.PICTURE_WB2_RED_GAIN, FeatureId.PICTURE_WB2_GREEN_GAIN,
            FeatureId.PICTURE_WB2_BLUE_GAIN, FeatureId.PICTURE_WB2_RED_OFFSET, FeatureId.PICTURE_WB2_GREEN_OFFSET, FeatureId.PICTURE_WB2_BLUE_OFFSET));
    /** The light of red, green and blue. */
    static final List<FeatureId> LIGHTS = Collections.unmodifiableList(Arrays.asList(FeatureId.PICTURE_LIGHT_RED, FeatureId.PICTURE_LIGHT_GREEN,
            FeatureId.PICTURE_LIGHT_BLUE));

    static final Table GAME_MODE = new Table(new String[]{"off", "on", "auto"},
            new int[]{GameState.OFF, GameState.ON, GameState.AUTO});
    // ------------------------------------------------------------------ the stock mode rules

    /**
     * What a 666 answer is: the getter reads the game picture itself while the game mode runs (the picture mode is locked
     * then), and this tree has neither user modes nor a list for Dolby Vision.
     */
    static PictureNow pictureNow(Integer raw) {
        return PictureNow.of(raw, false, PictureModes.model()::mode, Collections.emptySet(), null);
    }

    /** The game picture is on screen. */
    static boolean gamePicture(Integer raw) { return pictureNow(raw).kind == PictureNow.Kind.GAME; }

    /** Custom picture mode: the picture items, colour temperature, dynamic contrast, picture reset exist only here. */
    public static boolean custom(Integer raw) { return raw != null && raw == PM_CUSTOM; }

    /** Motion compensation and local contrast: Movie, TV and Custom (stock dayao tree). */
    public static boolean memcMode(Integer raw) {
        return raw != null && (raw == PM_MOVIE || raw == PM_TV || raw == PM_CUSTOM);
    }

    /** HDR: AI, Movie, Sport, TV, Custom and Office (not Performance, not Game). */
    static boolean hdrMode(Integer raw) {
        if (raw == null) return false;
        int pm = PictureNow.plain(raw);
        return pm == PictureNow.AI_ID || pm == PM_MOVIE || pm == PM_SPORT || pm == PM_TV || pm == PM_CUSTOM || pm == PM_OFFICE;
    }

    /** The style Custom, whose light levels answered: 1 to 10 for each colour. */
    static boolean customLight(Read r) { return custom(r.pictureMode) && r.style != null && r.style == STYLE_CUSTOM && lights(r.rgb); }

    /** An answer of 179 that the rows can show (stock brightness.json: 1 to 10). */
    static boolean lights(int[] rgb) {
        if (rgb == null || rgb.length < 3) return false;
        for (int i = 0; i < 3; i++) if (rgb[i] < COLOR_MIN || rgb[i] > COLOR_MAX) return false;
        return true;
    }

    /** "Original" changes the picture only for a signal smaller than the 1920 x 1080 panel (vendor needs >= 600 x 448). */
    static boolean originalFits(int[] hdmiInfo) {
        if (hdmiInfo == null || hdmiInfo.length < 2) return false;
        int w = hdmiInfo[0], h = hdmiInfo[1];
        return w >= 600 && h >= 448 && w < 1920 && h < 1080;
    }

    /** The aspect token of a 664 read: point-to-point as Original, Original as Auto where it does not fit, above 4 as Auto. */
    static String aspectToken(Integer v, boolean originalFits) {
        if (v == null) return null;
        int shown = v == ASPECT_POINT ? ASPECT_ORIGINAL : v;
        if (shown == ASPECT_ORIGINAL && !originalFits) shown = ASPECT_AUTO;
        return ASPECT.word(shown);
    }

    /** Light level 1..10 (stock brightness_adjustment_progress). */
    static boolean lampValue(int v) { return v >= 1 && v <= 10; }

    // ------------------------------------------------------------------ presence

    /** Ids still waiting for the module (menu.json pending); the adapter already handles them. */

    private static final FeatureId[] ALWAYS = {
            FeatureId.KEYSTONE_AK_NOW, FeatureId.KEYSTONE_MANUAL, FeatureId.KEYSTONE_ROTATION, FeatureId.KEYSTONE_REALTIME,
            FeatureId.KEYSTONE_ON_POWER, FeatureId.KEYSTONE_RESTORE, FeatureId.ZOOM_DIGITAL,
            FeatureId.FOCUS_AF_NOW, FeatureId.FOCUS_MANUAL, FeatureId.FOCUS_SMART,
            FeatureId.LAMP, FeatureId.LAMP_ECO, FeatureId.LAMP_OFF,
            FeatureId.PICTURE_MODE, FeatureId.PICTURE_PQ, FeatureId.PICTURE_COLOR_TEMP, FeatureId.PICTURE_MEMC,
            FeatureId.PICTURE_DYNAMIC_CONTRAST, FeatureId.PICTURE_PRO, FeatureId.PICTURE_NOISE, FeatureId.PICTURE_WB, FeatureId.PICTURE_WB2,
            FeatureId.PICTURE_WB2_RED_GAIN, FeatureId.PICTURE_WB2_GREEN_GAIN, FeatureId.PICTURE_WB2_BLUE_GAIN, FeatureId.PICTURE_WB2_RED_OFFSET,
            FeatureId.PICTURE_WB2_GREEN_OFFSET, FeatureId.PICTURE_WB2_BLUE_OFFSET, FeatureId.PICTURE_GAMMA_INDEX, FeatureId.PICTURE_LOCAL_CONTRAST,
            FeatureId.PICTURE_KEEP_CONTRAST, FeatureId.PICTURE_HDR_AUTO, FeatureId.PICTURE_STYLE, FeatureId.PICTURE_LIGHT_RED,
            FeatureId.PICTURE_LIGHT_GREEN, FeatureId.PICTURE_LIGHT_BLUE, FeatureId.PICTURE_LIGHT_RESET, FeatureId.PICTURE_RESET,
            FeatureId.HDMI_RANGE, FeatureId.HDMI_EDID, FeatureId.PICTURE_ASPECT,
            FeatureId.SOUND_MODE, FeatureId.SOUND_EQ, FeatureId.SOUND_EARC, FeatureId.SOUND_OUTPUT, FeatureId.SOUND_FORMAT,
            FeatureId.INPUT, FeatureId.BLUETOOTH, FeatureId.NETWORK, FeatureId.MIRRORING,
            FeatureId.GAME_MODE, FeatureId.PROJECTION_MODE, FeatureId.PROJECTION_REAR,
            FeatureId.SETTINGS_SYSTEM,
            FeatureId.SETTINGS_AMBIENT_SPEAKER, FeatureId.SETTINGS_CEC,
            FeatureId.SETTINGS_DIAGNOSTICS, FeatureId.SETTINGS_TEMPERATURE,
    };

    /**
     * What the Play 6 adapter implements: every row of the old Play 6 panel (no optical zoom: the Play 6 zoom is the
     * digital zoom and shift of zoom.digital) and the screen mirroring tile (the menu builds it only where the receiver
     * found Wi-Fi Direct on this unit). What this unit has is {@link #available}.
     */
    static Set<FeatureId> implemented() {
        LinkedHashSet<FeatureId> s = new LinkedHashSet<>();
        Collections.addAll(s, ALWAYS);
        s.add(FeatureId.EYE);
        return Collections.unmodifiableSet(s);
    }

    /**
     * What this unit has, asked when the menu is built (false: no row, no tile): eye protection only while the
     * image's NUI fifo reader is up (Device.hasEyeProtection: IGmpf 152 is sent only with it; ProjectorMenu builds the
     * menu again when that changes), power saving on the battery model only (stock eco_mode_switch).
     */
    static boolean available(FeatureId feature, boolean eyeReady, boolean battery) {
        switch (feature) {
            case EYE: return eyeReady;
            case LAMP_ECO: return battery;
            default: return true;
        }
    }

    // ------------------------------------------------------------------ the state

    /** One read of the Play 6 values (Play6Snapshot fields, copied by the adapter; null = not read / failed). */
    static final class Read {
        Integer source, hdr, pictureMode, lamp, soundEffect, putMode, memc, colorTemp, aspect, hdmiRange, edid;
        /** IGmpf 438, deg C. */
        Integer temperature;
        Boolean eye, eco, powerOnAk, moveAk, autoReverse, smartAf, dynContrast, earc;
        final Integer[] pq = new Integer[4];
        /** The professional rows: 670, IGmpf2 228, 651, 175, 649, the gains and offsets in the order of {@link #GAINS}, 179. */
        Integer noise, gamma, localContrast, style;
        Boolean hdrAuto;
        final Integer[] wb = new Integer[6];
        int[] rgb;
        /** The option Same contrast and DBLE everywhere, kept by the app. */
        boolean holdsContrast;
        int[] hdmiInfo;
        /** IGmpf2 identity guard open at the read. */
        boolean gmpf2;
        /** GameState.mode of IGmpf2 33. */
        int gameMode = GameState.UNKNOWN;
        /** The equalizer (audio/Play6Peq) can work now (the Play 6 speaker, DTS off); null = not read. */
        Boolean eqOk;
    }

    /** What {@code now} was read from, null while nothing was read. */
    static Read of(MenuState now) { return now == null ? null : (Read) now.source(); }

    private static String named(String token) { return token == null ? "" : token; }

    /** HDMI is the current source (696 == 1): the HDMI rows and game mode belong to it. */
    static boolean hdmi(Read r) { return r.source != null && r.source == SOURCE_HDMI1; }

    /** The Custom picture items (Play6Snapshot.pq order: IGmpf 692 / 694 / 690 / 688). */
    static final String[] PQ_ITEMS = {"brightness", "contrast", "saturation", "sharpness"};

    /** Rows that carry a value: one without a value now is not there, or its getter has failed ({@link Rows#failed}). */
    static final FeatureId[] VALUE_ROWS = {FeatureId.EYE, FeatureId.KEYSTONE_REALTIME, FeatureId.KEYSTONE_ON_POWER,
            FeatureId.FOCUS_SMART, FeatureId.LAMP, FeatureId.LAMP_ECO, FeatureId.PICTURE_MODE, FeatureId.PICTURE_COLOR_TEMP,
            FeatureId.PICTURE_MEMC, FeatureId.PICTURE_DYNAMIC_CONTRAST, FeatureId.PICTURE_NOISE, FeatureId.PICTURE_GAMMA_INDEX,
            FeatureId.PICTURE_LOCAL_CONTRAST, FeatureId.PICTURE_KEEP_CONTRAST, FeatureId.PICTURE_HDR_AUTO, FeatureId.PICTURE_STYLE,
            FeatureId.HDMI_RANGE, FeatureId.HDMI_EDID,
            FeatureId.PICTURE_ASPECT, FeatureId.SOUND_MODE, FeatureId.SOUND_EARC, FeatureId.GAME_MODE,
            FeatureId.PROJECTION_MODE, FeatureId.PROJECTION_REAR, FeatureId.SETTINGS_TEMPERATURE};

    /** The rows of the mode and the input of now, each with what was read for it. */
    private static final class Rows {
        final MenuState.Builder b;
        private final Set<String> answered;
        /** The getter of these has answered before and does not now: the row stays without a value ({@link org.lumen.menu.Known#FAILED}). */
        final Set<FeatureId> failed = EnumSet.noneOf(FeatureId.class);

        Rows(MenuState.Builder b, Set<String> answered) {
            this.b = b;
            this.answered = answered;
        }

        void put(FeatureId f, String value) {
            b.put(f, value);
            if (value == null && answered.contains(f.id)) failed.add(f);
        }

        void on(FeatureId f, Boolean value) { put(f, value == null ? null : value ? "on" : "off"); }

        /** A value outside of the slider is none, as the stock. */
        void number(FeatureId f, Integer value, boolean fits) {
            if (value == null) put(f, null);
            else if (fits) b.number(f, value);
        }
    }

    /**
     * The menu state of one read: the values the current mode and input have, every other row hidden (rule). {@code answered}: the rows (by id)
     * that some read before this one had a value for. {@code text} turns a string resource name into its text (the adapter's context; tests
     * pass the name back).
     */
    static MenuState state(Read r, java.util.function.Function<String, String> text, Set<String> answered) {
        MenuState.Builder b = MenuState.builder().source(r);
        if (r == null) return b.build();                       // nothing read: the menu says "not ready"
        Rows rows = new Rows(b, answered);
        rows.on(FeatureId.EYE, r.eye);
        b.format(HdrFormat.ofHdrType(r.hdr));                   // the picture page names the signal format (620)
        rows.on(FeatureId.KEYSTONE_REALTIME, r.moveAk);
        rows.on(FeatureId.KEYSTONE_ON_POWER, r.powerOnAk);
        if (r.gmpf2) rows.on(FeatureId.FOCUS_SMART, r.smartAf);
        rows.number(FeatureId.LAMP, r.lamp, r.lamp != null && lampValue(r.lamp));
        rows.on(FeatureId.LAMP_ECO, r.eco);
        // picture: in Game the mode is locked, the stock hint on top of the page
        rows.put(FeatureId.PICTURE_MODE, pictureNow(r.pictureMode).token);
        if (gamePicture(r.pictureMode)) b.note(MenuSpec.PICTURE, text.apply("p6_pic_game_hint"));
        boolean custom = custom(r.pictureMode);
        for (int i = 0; custom && i < PQ_ITEMS.length; i++) {
            Integer v = r.pq[i];
            rows.number(FeatureId.pq(PQ_ITEMS[i]), v, v != null && v >= 0 && v <= 100);
        }
        if (custom) {
            rows.put(FeatureId.PICTURE_COLOR_TEMP, r.colorTemp == null ? null : named(PictureModes.model().token(FeatureId.PICTURE_COLOR_TEMP, r.colorTemp)));
            if (r.gmpf2) rows.on(FeatureId.PICTURE_DYNAMIC_CONTRAST, r.dynContrast);
        } else {
            b.hide(FeatureId.PICTURE_RESET);
        }
        if (memcMode(r.pictureMode)) rows.put(FeatureId.PICTURE_MEMC, MEMC.word(r.memc));
        professional(rows, r, custom);
        // HDMI rows: only while the HDMI input is the current source
        if (hdmi(r)) {
            rows.put(FeatureId.HDMI_RANGE, HDMI_RANGE.word(r.hdmiRange));
            rows.put(FeatureId.HDMI_EDID, EDID.word(r.edid));
            rows.put(FeatureId.PICTURE_ASPECT, aspectToken(r.aspect, originalFits(r.hdmiInfo)));
            // Original only for a signal smaller than the panel (it changes nothing otherwise, stock image_ratio_none)
            if (!originalFits(r.hdmiInfo)) b.options(FeatureId.PICTURE_ASPECT, java.util.Arrays.asList("auto", "r4_3", "r16_9"));
            if (r.gmpf2) rows.put(FeatureId.GAME_MODE, r.gameMode < 0 ? null : GAME_MODE.token(r.gameMode));
        }
        rows.put(FeatureId.SOUND_MODE, SOUND_MODE.word(r.soundEffect));
        rows.on(FeatureId.SOUND_EARC, r.earc);
        // the Lumen equalizer on the Play 6 speaker: no entry while it cannot work (DTS on, another output)
        if (Boolean.FALSE.equals(r.eqOk)) b.hide(FeatureId.SOUND_EQ);
        rows.put(FeatureId.PROJECTION_MODE, r.putMode == null ? null : named(Placement.token(r.putMode, r.autoReverse)));
        rows.on(FeatureId.PROJECTION_REAR, Placement.rearShown(r.putMode));
        rows.put(FeatureId.SETTINGS_TEMPERATURE, TemperatureText.of(r.temperature));
        // every value row without a value now: of another mode or input, or of a unit without the thing
        MenuState probe = b.build();
        for (FeatureId f : VALUE_ROWS) if (!probe.has(f) && !rows.failed.contains(f)) b.hide(f);
        for (String item : PQ_ITEMS) if (!probe.has(FeatureId.pq(item)) && !rows.failed.contains(FeatureId.pq(item))) b.hide(FeatureId.pq(item));
        return b.build();
    }

    /** The rows behind picture.pro: each has its picture modes in the stock tree, and Game has none of them. */
    private static void professional(Rows rows, Read r, boolean custom) {
        MenuState.Builder b = rows.b;
        if (custom) {
            rows.put(FeatureId.PICTURE_NOISE, NOISE.word(r.noise));
            if (r.gmpf2) rows.put(FeatureId.PICTURE_GAMMA_INDEX, GAMMA.word(r.gamma));
            rows.put(FeatureId.PICTURE_STYLE, STYLE.word(r.style));
        }
        boolean gains = false, own = custom && r.colorTemp != null && r.colorTemp == CT_CUSTOM;
        for (int i = 0; i < GAINS.size(); i++) {
            Integer v = own ? r.wb[i] : null;
            b.number(GAINS.get(i), v).hideIf(GAINS.get(i), v == null);
            gains |= v != null;
        }
        b.hideIf(FeatureId.PICTURE_WB, !gains);
        if (memcMode(r.pictureMode)) rows.put(FeatureId.PICTURE_LOCAL_CONTRAST, LOCAL_CONTRAST.word(r.localContrast));
        if (r.pictureMode != null && !gamePicture(r.pictureMode)) b.on(FeatureId.PICTURE_KEEP_CONTRAST, r.holdsContrast);
        if (hdrMode(r.pictureMode)) rows.on(FeatureId.PICTURE_HDR_AUTO, r.hdrAuto);
        boolean light = customLight(r);
        for (int i = 0; i < LIGHTS.size(); i++) b.number(LIGHTS.get(i), light ? r.rgb[i] : null).hideIf(LIGHTS.get(i), !light);
        b.hideIf(FeatureId.PICTURE_LIGHT_RESET, !light);
    }

    /** The stock refusal of the game page: the game mode lives on the HDMI input only. Null = allowed. */
    static Note gamePage(Read r) {
        return r == null || hdmi(r) ? null : Note.of("panel_game_hdmi_only");
    }

    /** The game page ({@link MenuSpec#GAME}) takes the refusal of gamePage, every other page the module's default. */
    static boolean gameSection(String section) { return MenuSpec.GAME.equals(section); }

    /**
     * The stock refusal of a press before anything moves (the module's blocked hook), from the last read: the game
     * page off HDMI (stock game mode lives on the HDMI input only), the picture mode and the professional settings in Game
     * (locked, the stock hint), Performance with power saving on, a write the read already refuses with a note. Null = allowed (the write still checks on p6-hal).
     */
    static Note blocked(FeatureId feature, String value, Read r) {
        if (r == null) return null;                            // not read yet: the menu's not ready path
        // the list of modes and the page of the professional settings stay closed in Game
        if (value == null && feature != FeatureId.PICTURE_MODE && feature != FeatureId.PICTURE_PRO) return null;
        Note eco = EcoQuestion.refusal(feature, value, r.eco);
        if (eco != null) return eco;
        String no = refusal(feature, r);
        return no == null || no.isEmpty() ? null : Note.of(no);
    }

    /**
     * The stock questions (the module's confirm hook; title, message, yes button as string names), from the last read:
     * the Performance heat warning, a projection change that flips the picture, the HDMI mode (the source reconnects),
     * keystone restore, picture reset, the home screen switch, power saving the first time each way. Null = no question.
     */
    static Confirm confirm(FeatureId feature, String value, Read r, boolean ecoOnAsked, boolean ecoOffAsked) {
        switch (feature) {
            case KEYSTONE_RESTORE:
                return new Confirm("panel_reset_keystone", "panel_reset_keystone_msg", "panel_reset");
            case PICTURE_RESET:
                return new Confirm("panel_picture_reset", "p6_pic_reset_msg", "panel_reset");
            default:
                break;
        }
        if (r == null || value == null) return null;
        switch (feature) {
            case PICTURE_MODE: {
                Integer m = PictureModes.model().wire(feature, value);
                return m != null && m == PM_PERFORMANCE && !m.equals(r.pictureMode)
                        ? new Confirm("panel_pm_performance", "panel_pm_performance_msg", "panel_switch") : null;
            }
            case HDMI_EDID: {
                Integer v = EDID.wire(value);
                return v != null && !v.equals(r.edid) ? new Confirm("hdmi_mode", "hdmi_mode_note", "panel_switch") : null;
            }
            case LAMP_ECO: {
                boolean on = "on".equals(value);
                if (on == Boolean.TRUE.equals(r.eco) || (on ? ecoOnAsked : ecoOffAsked)) return null;
                return EcoQuestion.of(on);
            }
            default:
                return null;
        }
    }

    /**
     * A write the current mode or input refuses before any call: null = may go to the device, "" = refused without
     * a note, else the string resource name of the note. {@code r} is the read right before the write.
     */
    static String refusal(FeatureId feature, Read r) {
        if (feature.parent == FeatureId.PICTURE_PQ || FeatureId.PICTURE_COLOR_TEMP == feature
                || FeatureId.PICTURE_RESET == feature) {
            return custom(r.pictureMode) ? null : "";
        }
        if (GAINS.contains(feature)) return custom(r.pictureMode) && r.colorTemp != null && r.colorTemp == CT_CUSTOM ? null : "";
        if (LIGHTS.contains(feature)) return customLight(r) ? null : "";
        switch (feature) {
            case PICTURE_MODE:
                if (gamePicture(r.pictureMode)) return "p6_pic_game_hint";
                return r.pictureMode == null ? "" : null;      // not read: not shown, so not changed either
            case PICTURE_PRO:
                return gamePicture(r.pictureMode) ? "p6_pic_game_hint" : null;
            case PICTURE_NOISE:
            case PICTURE_STYLE:
                return custom(r.pictureMode) ? null : "";
            case PICTURE_GAMMA_INDEX:
                return custom(r.pictureMode) && r.gmpf2 ? null : "";
            case PICTURE_LOCAL_CONTRAST:
                return memcMode(r.pictureMode) ? null : "";
            case PICTURE_KEEP_CONTRAST:
                return r.pictureMode == null || gamePicture(r.pictureMode) ? "" : null;
            case PICTURE_HDR_AUTO:
                return hdrMode(r.pictureMode) ? null : "";
            case PICTURE_LIGHT_RESET:
                return customLight(r) ? null : "";
            case PICTURE_DYNAMIC_CONTRAST:
                return custom(r.pictureMode) && r.gmpf2 ? null : "";
            case PICTURE_MEMC:
                return memcMode(r.pictureMode) ? null : "";
            case HDMI_RANGE:
            case HDMI_EDID:
            case PICTURE_ASPECT:
                return hdmi(r) ? null : "panel_game_hdmi_only";
            case GAME_MODE:
                if (!hdmi(r)) return "panel_game_hdmi_only";
                return r.gmpf2 && GAME_MODE.token(r.gameMode) != null ? null : "toast_not_ready";
            case FOCUS_SMART:
                return r.gmpf2 ? null : "toast_not_ready";
            default:
                return null;
        }
    }
}
