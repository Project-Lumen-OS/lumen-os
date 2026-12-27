// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.control.Words;
import org.lumen.menu.FeatureId;
import org.lumen.menu.HdrFormat;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.menu.PictureNow;
import org.lumen.menu.ProjectorFeatures.Confirm;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.menu.TemperatureText;
import org.lumen.projector.game.GameState;
import org.lumen.projector.geometry.Placement;
import org.lumen.projector.picture.PictureModes;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Play 6 (dragon_healthy): the plain-Java rules of the Play 6 adapter of the shared projector menu
 * (apps/core/lumen-menu, profile devices/g0058/menu.json). No Android and no HAL here, so Play6MenuGatesTest walks every
 * picture mode, input and state. {@link #ROWS} has each row once: where the stock dayao tree has it and what it shows. The state of the
 * menu, the refusals and the list of the rows with a value come from there. What a row sends is in {@link Play6Rows}.
 *
 * <p>Lumen rule on the Play 6: a row the current mode or input does not have is never shown (MenuState.hide, never a
 * disabled row, never a value of another mode), a row whose getter failed neither, and a write to it is refused
 * without any call. The hooks of the shared menu come from here too: the stock refusals before
 * a press (blocked), the stock questions (confirm) and what this unit has (available).
 */
public final class Play6MenuGates {
    private Play6MenuGates() {}

    // ------------------------------------------------------------------ wire values (Play6Gmpf)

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
    /** IGmpf 684 / 685: cool 0, standard 1, warm 2, custom 3. */
    static final int CT_CUSTOM = 3;
    /** IGmpf 174 / 175: the picture style whose light is set per colour. */
    private static final int STYLE_CUSTOM = 6;
    /** IGmpf 178 / 179: the light levels of the three colours. */
    static final int COLOR_MIN = 1, COLOR_MAX = 10;

    // ------------------------------------------------------------------ the words of the lists and their wire values

    /** IGmpf 669 motion compensation. */
    static final Words MEMC = Words.counted("off", "low", "medium", "high");
    /** IGmpf 635 HDMI colour range. */
    static final Words HDMI_RANGE = Words.counted("auto", "full", "limited");
    /** IGmpf 660 HDMI mode: compatible = HDMI 1.4, enhanced = HDMI 2.0. */
    static final Words EDID = Words.of("compat", EDID_14, "enhanced", EDID_20);
    /** IGmpf 665 aspect ratio in the stock order (image_ratio_auto, _4_3, _16_9, _none). */
    static final Words ASPECT = Words.of("auto", ASPECT_AUTO, "r4_3", ASPECT_4_3, "r16_9", ASPECT_16_9, "original", ASPECT_ORIGINAL);
    /** IGmpf 61 sound modes (stock sound_effect order). */
    static final Words SOUND_MODE = Words.of("ai", 3, "music", 2, "movie", 1, "karaoke", 4, "sports", 12, "standard", 20);
    /** IGmpf 671 noise reduction and 655 local contrast. */
    static final Words NOISE = Words.counted("off", "low", "medium", "high", "auto");
    static final Words LOCAL_CONTRAST = Words.counted("off", "low", "medium", "high");
    /** IGmpf2 229: a gamma of 1.8 to 2.6. */
    static final Words GAMMA = Words.counted("g1_8", "g1_9", "g2_0", "g2_1", "g2_2", "g2_3", "g2_4", "g2_5", "g2_6");
    /** IGmpf 174 picture style (stock color_style_*): Standard, Movie D65, Office, Custom. */
    static final Words STYLE = Words.of("standard", 0, "movie", 16, "office", 12, "custom", STYLE_CUSTOM);
    static final Words GAME_MODE = Words.of("off", GameState.OFF, "on", GameState.ON, "auto", GameState.AUTO);
    /** The white balance of the colour temperature Custom, red, green and blue: IGmpf 683 681 679, then the offsets 677 675 673. */
    static final List<FeatureId> GAINS = List.of(FeatureId.PICTURE_WB2_RED_GAIN, FeatureId.PICTURE_WB2_GREEN_GAIN, FeatureId.PICTURE_WB2_BLUE_GAIN,
            FeatureId.PICTURE_WB2_RED_OFFSET, FeatureId.PICTURE_WB2_GREEN_OFFSET, FeatureId.PICTURE_WB2_BLUE_OFFSET);
    /** The light of red, green and blue. */
    static final List<FeatureId> LIGHTS = List.of(FeatureId.PICTURE_LIGHT_RED, FeatureId.PICTURE_LIGHT_GREEN, FeatureId.PICTURE_LIGHT_BLUE);
    /** The Custom picture items (IGmpf 692 / 694 / 690 / 688). */
    static final List<FeatureId> SLIDERS = List.of(FeatureId.PQ_BRIGHTNESS, FeatureId.PQ_CONTRAST, FeatureId.PQ_SATURATION, FeatureId.PQ_SHARPNESS);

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

    /** The colour temperature Custom, whose gains and offsets the user sets. */
    private static boolean customWhite(Read r) { return custom(r.pictureMode) && r.colorTemp != null && r.colorTemp == CT_CUSTOM; }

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

    /** The aspect token of a 664 read: point-to-point as Original, Original as Auto where it does not fit. */
    static String aspectToken(Integer v, boolean originalFits) {
        if (v == null) return null;
        int shown = v == ASPECT_POINT ? ASPECT_ORIGINAL : v;
        if (shown == ASPECT_ORIGINAL && !originalFits) shown = ASPECT_AUTO;
        return word(ASPECT, shown);
    }

    /** Light level 1..10 (stock brightness_adjustment_progress). */
    static boolean lampValue(int v) { return v >= 1 && v <= 10; }

    /** A Custom picture item, a gain or an offset. */
    static boolean percent(int v) { return v >= 0 && v <= 100; }

    // ------------------------------------------------------------------ the rows

    /** One read of the Play 6 values ({@link Play6Reader}); null = not read / failed. */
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
        /** IGmpf 662 {width, height, interlace, isHdmiMode, frameRate x 100}. */
        int[] hdmiInfo;
        /** IGmpf2 identity guard open at the read. */
        boolean gmpf2;
        /** GameState.mode of IGmpf2 33. */
        int gameMode = GameState.UNKNOWN;
        /** The equalizer (audio/Play6Peq) can work now (the Play 6 speaker, DTS off); null = not read. */
        Boolean eqOk;
        /** Of the ambient speaker page: IGmpf2 71, the stock gate of the ambient light settings, and 70, what closing the projector does. */
        Boolean ambientOk;
        Integer slideFunc;
    }

    /** What {@code now} was read from, null while nothing was read. */
    static Read of(MenuState now) { return now == null ? null : (Read) now.source(); }

    /** The answers of a rule beside null, which lets a write go: refused without a note, or with the text of this name. */
    private static final String QUIET = "", NOT_READY = "toast_not_ready", HDMI_ONLY = "panel_game_hdmi_only", IN_GAME = "p6_pic_game_hint";

    /** What a row shows for a number that its slider has no place for: the row is not there. */
    private static final String NO_PLACE = "-";

    /**
     * One row. {@code refusal}: why it is not there in the mode and on the input of now, so nothing is written either, null when it is. {@code word}: what it shows, null for
     * a value that was not read; a row without {@code word} has no value at all.
     */
    private record Row(FeatureId feature, Function<Read, String> refusal, Function<Read, String> word) {}

    private static String anywhere(Read r) { return null; }

    private static String inCustom(Read r) { return custom(r.pictureMode) ? null : QUIET; }

    /** The gamma and the dynamic contrast are calls of IGmpf2. */
    private static String inCustomGmpf2(Read r) { return r.gmpf2 ? inCustom(r) : QUIET; }

    private static String inMemcModes(Read r) { return memcMode(r.pictureMode) ? null : QUIET; }

    private static String onHdmi(Read r) { return hdmi(r) ? null : HDMI_ONLY; }

    private static String onOff(Boolean on) { return on == null ? null : on ? "on" : "off"; }

    /** Null for a value that was not read, "" for one outside of the stock list, which keeps the list open with nothing marked. */
    private static String word(Words words, Integer wire) { return wire == null ? null : named(words.word(wire)); }

    private static String named(String token) { return token == null ? "" : token; }

    private static final List<Row> ROWS = rows();

    private static List<Row> rows() {
        List<Row> all = new ArrayList<>(List.of(
                new Row(FeatureId.EYE, Play6MenuGates::anywhere, r -> onOff(r.eye)),
                new Row(FeatureId.KEYSTONE_REALTIME, Play6MenuGates::anywhere, r -> onOff(r.moveAk)),
                new Row(FeatureId.KEYSTONE_ON_POWER, Play6MenuGates::anywhere, r -> onOff(r.powerOnAk)),
                new Row(FeatureId.FOCUS_SMART, r -> r.gmpf2 ? null : NOT_READY, r -> onOff(r.smartAf)),
                new Row(FeatureId.LAMP, Play6MenuGates::anywhere, r -> r.lamp == null ? null : lampValue(r.lamp) ? r.lamp.toString() : NO_PLACE),
                new Row(FeatureId.LAMP_ECO, Play6MenuGates::anywhere, r -> onOff(r.eco)),
                // locked in Game, whose name the row shows
                new Row(FeatureId.PICTURE_MODE, r -> gamePicture(r.pictureMode) ? IN_GAME : r.pictureMode == null ? QUIET : null, r -> pictureNow(r.pictureMode).token),
                new Row(FeatureId.PICTURE_RESET, Play6MenuGates::inCustom, null),
                new Row(FeatureId.PICTURE_COLOR_TEMP, Play6MenuGates::inCustom,
                        r -> r.colorTemp == null ? null : named(PictureModes.model().token(FeatureId.PICTURE_COLOR_TEMP, r.colorTemp))),
                new Row(FeatureId.PICTURE_DYNAMIC_CONTRAST, Play6MenuGates::inCustomGmpf2, r -> onOff(r.dynContrast)),
                new Row(FeatureId.PICTURE_MEMC, Play6MenuGates::inMemcModes, r -> word(MEMC, r.memc)),
                new Row(FeatureId.PICTURE_NOISE, Play6MenuGates::inCustom, r -> word(NOISE, r.noise)),
                new Row(FeatureId.PICTURE_GAMMA_INDEX, Play6MenuGates::inCustomGmpf2, r -> word(GAMMA, r.gamma)),
                new Row(FeatureId.PICTURE_STYLE, Play6MenuGates::inCustom, r -> word(STYLE, r.style)),
                new Row(FeatureId.PICTURE_LOCAL_CONTRAST, Play6MenuGates::inMemcModes, r -> word(LOCAL_CONTRAST, r.localContrast)),
                new Row(FeatureId.PICTURE_KEEP_CONTRAST, r -> r.pictureMode == null || gamePicture(r.pictureMode) ? QUIET : null, r -> onOff(r.holdsContrast)),
                new Row(FeatureId.PICTURE_HDR_AUTO, r -> hdrMode(r.pictureMode) ? null : QUIET, r -> onOff(r.hdrAuto)),
                new Row(FeatureId.PICTURE_LIGHT_RESET, r -> customLight(r) ? null : QUIET, null),
                new Row(FeatureId.HDMI_RANGE, Play6MenuGates::onHdmi, r -> word(HDMI_RANGE, r.hdmiRange)),
                new Row(FeatureId.HDMI_EDID, Play6MenuGates::onHdmi, r -> word(EDID, r.edid)),
                new Row(FeatureId.PICTURE_ASPECT, Play6MenuGates::onHdmi, r -> aspectToken(r.aspect, originalFits(r.hdmiInfo))),
                new Row(FeatureId.GAME_MODE, r -> hdmi(r) && !r.gmpf2 ? NOT_READY : onHdmi(r), r -> GAME_MODE.word(r.gameMode)),
                new Row(FeatureId.SOUND_MODE, Play6MenuGates::anywhere, r -> word(SOUND_MODE, r.soundEffect)),
                new Row(FeatureId.SOUND_EARC, Play6MenuGates::anywhere, r -> onOff(r.earc)),
                new Row(FeatureId.PROJECTION_MODE, Play6MenuGates::anywhere, r -> r.putMode == null ? null : named(Placement.token(r.putMode, r.autoReverse))),
                new Row(FeatureId.PROJECTION_REAR, Play6MenuGates::anywhere, r -> onOff(Placement.rearShown(r.putMode))),
                new Row(FeatureId.SETTINGS_TEMPERATURE, Play6MenuGates::anywhere, r -> TemperatureText.of(r.temperature))));
        for (int i = 0; i < SLIDERS.size(); i++) {
            int item = i;
            all.add(new Row(SLIDERS.get(i), Play6MenuGates::inCustom, r -> r.pq[item] == null ? null : percent(r.pq[item]) ? r.pq[item].toString() : NO_PLACE));
        }
        for (int i = 0; i < GAINS.size(); i++) {
            int item = i;
            all.add(new Row(GAINS.get(i), r -> customWhite(r) ? null : QUIET, r -> r.wb[item] == null ? NO_PLACE : r.wb[item].toString()));
        }
        for (int i = 0; i < LIGHTS.size(); i++) {
            int color = i;
            all.add(new Row(LIGHTS.get(i), r -> customLight(r) ? null : QUIET, r -> Integer.toString(r.rgb[color])));
        }
        return List.copyOf(all);
    }

    private static final Map<FeatureId, Row> BY_FEATURE = ROWS.stream().collect(Collectors.toMap(Row::feature, r -> r));

    /** Rows that carry a value: one without a value now is not there, or its getter has failed. */
    static final FeatureId[] VALUE_ROWS = ROWS.stream().filter(r -> r.word != null).map(Row::feature).toArray(FeatureId[]::new);

    /** The screens, tiles, pages and actions, which have neither a value nor a rule here. */
    private static final List<FeatureId> OTHERS = List.of(
            FeatureId.KEYSTONE_AK_NOW, FeatureId.KEYSTONE_MANUAL, FeatureId.KEYSTONE_ROTATION, FeatureId.KEYSTONE_RESTORE, FeatureId.ZOOM_DIGITAL,
            FeatureId.FOCUS_AF_NOW, FeatureId.FOCUS_MANUAL, FeatureId.LAMP_OFF, FeatureId.PICTURE_PQ, FeatureId.PICTURE_PRO, FeatureId.PICTURE_WB, FeatureId.PICTURE_WB2,
            FeatureId.SOUND_EQ, FeatureId.SOUND_OUTPUT, FeatureId.SOUND_FORMAT, FeatureId.INPUT, FeatureId.BLUETOOTH, FeatureId.NETWORK, FeatureId.MIRRORING,
            FeatureId.SETTINGS_SYSTEM, FeatureId.SETTINGS_AMBIENT_SPEAKER, FeatureId.SETTINGS_CEC, FeatureId.SETTINGS_DIAGNOSTICS);

    private static final Set<FeatureId> IMPLEMENTED = implementedRows();

    private static Set<FeatureId> implementedRows() {
        Set<FeatureId> all = new LinkedHashSet<>(OTHERS);
        for (Row r : ROWS) all.add(r.feature.row());
        return Collections.unmodifiableSet(all);
    }

    // ------------------------------------------------------------------ presence

    /**
     * What the Play 6 adapter implements: every row of the old Play 6 panel (no optical zoom: the Play 6 zoom is the
     * digital zoom and shift of zoom.digital) and the screen mirroring tile (the menu builds it only where the receiver
     * found Wi-Fi Direct on this unit). What this unit has is {@link #available}.
     */
    static Set<FeatureId> implemented() { return IMPLEMENTED; }

    /**
     * What this unit has, asked when the menu is built (false: no row, no tile): eye protection only while the
     * image's NUI fifo reader is up (Device.hasEyeProtection: IGmpf 152 is sent only with it; ProjectorMenu builds the
     * menu again when that changes), power saving on the battery model only (stock eco_mode_switch).
     */
    static boolean available(FeatureId feature, boolean eyeReady, boolean battery) {
        return switch (feature) {
            case EYE -> eyeReady;
            case LAMP_ECO -> battery;
            default -> true;
        };
    }

    // ------------------------------------------------------------------ the state

    /** HDMI is the current source (696 == 1): the HDMI rows and game mode belong to it. */
    static boolean hdmi(Read r) { return r.source != null && r.source == SOURCE_HDMI1; }

    /**
     * The menu state of one read: the values the current mode and input have, every other row hidden (rule). {@code answered}: the rows (by id)
     * that some read before this one had a value for. Such a row stays without a value when its getter fails now ({@link org.lumen.menu.Known#FAILED}).
     * {@code text} turns a string resource name into its text (the adapter's context; tests pass the name back).
     */
    static MenuState state(Read r, Function<String, String> text, Set<String> answered) {
        MenuState.Builder b = MenuState.builder().source(r);
        if (r == null) return b.build();                       // nothing read: the menu says "not ready"
        b.format(HdrFormat.ofHdrType(r.hdr));                   // the picture page names the signal format (620)
        boolean game = gamePicture(r.pictureMode);
        if (game) b.note(MenuSpec.PICTURE, text.apply(IN_GAME));
        for (Row row : ROWS) {
            boolean there = row.refusal.apply(r) == null || game && row.feature == FeatureId.PICTURE_MODE;
            String word = there && row.word != null ? row.word.apply(r) : null;
            boolean failed = there && word == null && answered.contains(row.feature.id);
            if (word != null && !word.equals(NO_PLACE)) b.put(row.feature, word);
            else if (!there || row.word != null && !failed) b.hide(row.feature);
        }
        b.hideIf(FeatureId.PICTURE_WB, !customWhite(r) || Arrays.stream(r.wb).allMatch(Objects::isNull));
        // Original only for a signal smaller than the panel (it changes nothing otherwise, stock image_ratio_none)
        if (hdmi(r) && !originalFits(r.hdmiInfo)) b.options(FeatureId.PICTURE_ASPECT, List.of("auto", "r4_3", "r16_9"));
        // the Lumen equalizer on the Play 6 speaker: no entry while it cannot work (DTS on, another output)
        return b.hideIf(FeatureId.SOUND_EQ, Boolean.FALSE.equals(r.eqOk)).build();
    }

    /** The stock refusal of the game page: the game mode lives on the HDMI input only. Null = allowed. */
    static Note gamePage(Read r) { return r == null || hdmi(r) ? null : Note.of(HDMI_ONLY); }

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
     * the Performance heat warning, the HDMI mode (the source reconnects), keystone restore, picture reset, power saving the
     * first time each way. Null = no question.
     */
    static Confirm confirm(FeatureId feature, String value, Read r, boolean ecoOnAsked, boolean ecoOffAsked) {
        if (feature == FeatureId.KEYSTONE_RESTORE) return new Confirm("panel_reset_keystone", "panel_reset_keystone_msg", "panel_reset");
        if (feature == FeatureId.PICTURE_RESET) return new Confirm("panel_picture_reset", "p6_pic_reset_msg", "panel_reset");
        if (r == null || value == null) return null;
        switch (feature) {
            case PICTURE_MODE: {
                Integer m = PictureModes.model().wire(feature, value);
                return m != null && m == PM_PERFORMANCE && !m.equals(r.pictureMode)
                        ? new Confirm("panel_pm_performance", "panel_pm_performance_msg", "panel_switch") : null;
            }
            case HDMI_EDID: {
                Integer v = EDID.number(value);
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
        if (feature == FeatureId.PICTURE_PRO) return gamePicture(r.pictureMode) ? IN_GAME : null;      // a page, closed in Game
        Row row = BY_FEATURE.get(feature);
        String no = row == null ? null : row.refusal.apply(r);
        if (no == null && feature == FeatureId.GAME_MODE && row.word.apply(r) == null) return NOT_READY;
        return no;
    }
}
