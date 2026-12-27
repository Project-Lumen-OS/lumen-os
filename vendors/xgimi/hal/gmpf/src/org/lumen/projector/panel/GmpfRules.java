// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.aipq.AutoSwitch;
import org.lumen.aipq.DolbyScreen;
import org.lumen.aipq.HdrScreen;
import org.lumen.aipq.StyleFilter;
import org.lumen.menu.FeatureId;
import org.lumen.menu.HdrFormat;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.menu.PictureNow;
import org.lumen.menu.PictureSettingsRule;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.menu.TemperatureText;
import org.lumen.menu.ThreeDMode;
import org.lumen.projector.geometry.Placement;
import org.lumen.projector.hal.HsyType;
import org.lumen.projector.hal.WbItem;
import org.lumen.projector.picture.PictureModes;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * What the menu of every gmpf projector shows for what was read, in one place for both families: a row that the unit does not
 * have, or that belongs to an HDMI input that is not on screen, is not there. A getter that never answered is of a unit without
 * the thing, so its row is not there either; one that has answered before and does not now has failed, and its row stays without
 * a value ({@link org.lumen.menu.Known}). What a stock makes different is its {@link GmpfStock}. Plain Java.
 */
public final class GmpfRules {
    private GmpfRules() {}

    /** The texts of the app by the name of the string resource. */
    interface Text {
        String get(String name, Object... args);
    }

    static final PictureNow UNREAD = pictureNow(null, Collections.emptySet(), null);
    /** The lumens mode that the picture mode Office holds (stock DisplayHelper). */
    private static final int LUMENS_OFFICE = 12;
    /** The confirmed output path of the built-in speaker. */
    static final int SPEAKER = 0;
    private static final FeatureId[] SLIDERS = {FeatureId.PQ_BRIGHTNESS, FeatureId.PQ_CONTRAST, FeatureId.PQ_SATURATION, FeatureId.PQ_SHARPNESS};

    /**
     * What an answer of getPictureMode is on this model. The getter of these vendors answers the game picture itself while
     * it runs. {@code users}: the ids of the user's modes; {@code dolby}: the mode of a film in Dolby Vision, null without one.
     */
    public static PictureNow pictureNow(Integer raw, Set<Integer> users, String dolby) {
        return PictureNow.of(raw, false, PictureModes.model()::mode, users, dolby);
    }

    /** A state of the rows of one unit: what is said about another row stays out. */
    private static final class Rows {
        final MenuState.Builder b = MenuState.builder();
        private final Set<FeatureId> here;
        private final Set<String> answered;

        Rows(Set<FeatureId> here, Set<String> answered) {
            this.here = here;
            this.answered = answered;
        }

        boolean has(FeatureId f) { return here.contains(f.row()); }

        Rows put(FeatureId f, String value) {
            if (has(f)) b.put(f, value);
            return this;
        }

        Rows on(FeatureId f, Boolean value) {
            if (has(f)) b.on(f, value);
            return this;
        }

        Rows number(FeatureId f, Integer value) {
            if (has(f)) b.number(f, value);
            return this;
        }

        Rows hideIf(FeatureId f, boolean yes) {
            if (has(f)) b.hideIf(f, yes);
            return this;
        }

        /** {@code yes}: the getter of the row did not answer. */
        Rows unread(FeatureId f, boolean yes) { return hideIf(f, yes && !answered.contains(f.id)); }

        /** The option {@code token} of a list for the answer {@code raw}. An answer that the list does not have is none of its options now: the row is not there. */
        Rows listed(FeatureId f, boolean there, Integer raw, String token) {
            return put(f, there ? token : null).hideIf(f, !there || raw != null && token == null).unread(f, raw == null);
        }
    }

    /**
     * {@code in.failed}: the vendor did not answer, only what the app keeps is shown. {@code answered}: the rows (by id) that some
     * read before this one had a value for.
     */
    static MenuState state(GmpfStock stock, Snapshot in, Text t, Set<String> answered) {
        Rows r = new Rows(stock.features(), answered);
        r.b.hdr(HdrFormat.ofHdrType(in.hdr));
        r.on(FeatureId.EYE, in.eye).put(FeatureId.EYE_ELDER_COLOR, in.elderColor)
                .hideIf(FeatureId.EYE_ELDER_COLOR, !in.failed && in.elderColor == null);
        r.on(FeatureId.POWER_ON_AC, in.powerOnAc).put(FeatureId.SETTINGS_TEMPERATURE, TemperatureText.of(in.temperature));
        optional(r, FeatureId.SETTINGS_HIGH_ALTITUDE, in.highAltitude, !in.failed);
        optional(r, FeatureId.LAMP_ECO, in.eco, !in.failed);
        geometry(r, in);
        picture(r, stock, in, t);
        professional(r, stock, in, t);
        hdmi(r, in);
        game(r, stock, in, t);
        sound(r, stock, in, t);
        return r.b.source(in.failed ? null : in).build();
    }

    private static void geometry(Rows r, Snapshot in) {
        r.on(FeatureId.KEYSTONE_REALTIME, in.keystoneOnMove).on(FeatureId.KEYSTONE_ON_MOVE, in.keystoneOnMove)
                .on(FeatureId.KEYSTONE_ON_POWER, in.keystoneOnPower).on(FeatureId.KEYSTONE_CURTAIN, in.curtain)
                .on(FeatureId.KEYSTONE_OBSTACLE, in.obstacle).on(FeatureId.FOCUS_SMART, in.smartFocus);
        r.put(FeatureId.PROJECTION_MODE, Placement.token(in.putMode, in.autoFlip)).on(FeatureId.PROJECTION_REAR, Placement.rearShown(in.putMode));
    }

    private static void picture(Rows r, GmpfStock stock, Snapshot in, Text t) {
        boolean ok = !in.failed;
        PictureModes modes = PictureModes.model();
        r.number(FeatureId.LAMP, in.lamp).on(FeatureId.BOOST, in.boost);
        r.put(FeatureId.PICTURE_MODE, in.picture.token);
        for (int i = 0; i < SLIDERS.length; i++) r.number(SLIDERS[i], in.pq[i]).unread(SLIDERS[i], ok && in.pq[i] == null);
        if (in.lumensMode != null) {
            String now = modes.token(FeatureId.PICTURE_COLOR_TEMP, in.lumensMode);
            r.put(FeatureId.PICTURE_COLOR_TEMP, now != null ? now : stock.unlisted());
            if (in.lumensMode == LUMENS_OFFICE && stock.officeColorTemp() != null) {
                r.b.placeholder(FeatureId.PICTURE_COLOR_TEMP, t.get(stock.officeColorTemp()));
            }
        }
        r.unread(FeatureId.PICTURE_COLOR_TEMP, ok && in.lumensMode == null);
        if (ok) r.listed(FeatureId.PICTURE_MEMC, true, in.memc, GmpfTables.MEMC.token(in.memc));
        optional(r, FeatureId.PICTURE_AI_CONTRAST, in.aiContrast, ok);
        optional(r, FeatureId.PICTURE_SUPER_RES, in.superRes, ok);
        optional(r, FeatureId.PICTURE_DBLE_OFF_3D, in.dbleOff3d, ok);
        optional(r, FeatureId.PICTURE_NATIVE_FPS_OFF_3D, in.nativeFpsOff3d, ok);
        optional(r, FeatureId.PICTURE_ANTI_RBE, in.antiRbe, ok);
        r.on(FeatureId.PICTURE_AUTO_SWITCH, in.autoSwitch).hideIf(FeatureId.PICTURE_AUTO_SWITCH, ok && !autoSwitchShown(in));
        boolean dolby = in.hdr != null && DolbyScreen.shown(in.hdr);
        r.number(FeatureId.PICTURE_DV_SCREEN_SIZE, in.dolbySize).number(FeatureId.PICTURE_DV_SCREEN_GAIN, in.dolbyGain).hideIf(FeatureId.PICTURE_DV_SCREEN, ok && !dolby);
        hdrScreen(r, in, ok);
        r.put(FeatureId.PICTURE_STYLE_FILTER, in.styleFilter).hideIf(FeatureId.PICTURE_STYLE_FILTER, !StyleFilter.FILTER.equals(in.styleFilter));
        r.on(FeatureId.PICTURE_ULTRA120, in.ultra120);
        ThreeDMode m = ThreeDMode.read(in.format3d, in.to2d);
        r.put(FeatureId.PICTURE_3D, m == null ? null : m.token);
        r.put(FeatureId.PICTURE_CUSTOM_BASE, modes.token(FeatureId.PICTURE_CUSTOM_BASE, in.customBase));
    }

    /** Whether the page of the HDR screen is one of the picture on screen. HLG has none: capacity_hdr_screen is 55 on the T10, the one model with the page. */
    static boolean hdrScreenShown(Integer hdr) { return hdr != null && HdrScreen.shown(hdr, false); }

    private static void hdrScreen(Rows r, Snapshot in, boolean ok) {
        r.hideIf(FeatureId.PICTURE_HDR, ok && !hdrScreenShown(in.hdr));
        if (in.hdrScreen == null || in.pictureMode == null) return;
        int[] sizes = HdrScreen.GMPF.sizes(in.pictureMode);
        if (r.has(FeatureId.PICTURE_HDR_SCREEN_SIZE)) r.b.options(FeatureId.PICTURE_HDR_SCREEN_SIZE, Arrays.stream(sizes).mapToObj(String::valueOf).collect(Collectors.toList()));
        int gain = HdrScreen.gainAllowed(in.pictureMode) ? in.hdrScreen[0] : DolbyScreen.GAIN_DEFAULT, size = in.hdrScreen[1];
        r.number(FeatureId.PICTURE_HDR_SCREEN_SIZE, Arrays.stream(sizes).anyMatch(s -> s == size) ? size : null)
                .number(FeatureId.PICTURE_HDR_SCREEN_GAIN, DolbyScreen.isGain(gain) ? gain : null);
    }

    private static boolean autoSwitchShown(Snapshot in) {
        return in.autoSwitch != null && in.pictureMode != null && in.hdr != null && AutoSwitch.shown(in.pictureMode, in.autoSwitch, in.hdr);
    }

    // ------------------------------------------------------------------ the professional picture settings

    /** The gamma that is a number, not a curve. */
    private static final String MANUAL = "manual";
    /** The first of the vendor's numbers for a curve. */
    private static final int CURVES = 10;

    /** Without a read of them, while the stock keeps their page closed, none is there. */
    private static void professional(Rows r, GmpfStock stock, Snapshot in, Text t) {
        ProValues p = in.pro != null ? in.pro : new ProValues();
        boolean ok = !in.failed, open = in.pro != null;
        if (stock.namesInput() && in.pro != null) r.b.note(FeatureId.PICTURE_WB, inputOf(in, t));
        for (WbItem i : WbItem.values()) {
            FeatureId f = GmpfTables.GAINS.get(i.ordinal());
            shown(r.number(f, p.wb(i)), f, open, p.wb(i) != null, ok);
        }
        r.hideIf(FeatureId.PICTURE_WB2, ok && !p.anyWb());
        r.put(FeatureId.PICTURE_WB11_LEVEL, p.point == null ? null : GmpfTables.LEVELS.token(p.level));
        for (int i = 0; i < GmpfTables.POINT.size(); i++) r.number(GmpfTables.POINT.get(i), p.point == null ? null : p.point[i]);
        r.hideIf(FeatureId.PICTURE_WB11, ok && p.point == null);
        boolean colors = p.allColors();
        r.put(FeatureId.PICTURE_CC_COLOR, colors ? GmpfTables.COLORS.token(in.color) : null);
        for (HsyType h : HsyType.values()) r.number(GmpfTables.CORRECTION.get(h.ordinal()), colors ? p.colors(h)[in.color] : null);
        r.hideIf(FeatureId.PICTURE_CC, ok && !colors);
        String space = GmpfTables.GAMUT.token(p.colorSpace);
        r.put(FeatureId.PICTURE_GAMUT, p.colorSpace == null ? null : space != null ? space : "");
        r.on(FeatureId.PICTURE_COLOR_OPT, p.colorOpt).on(FeatureId.PICTURE_HDR_MAPPING, p.hdrMapping).on(FeatureId.PICTURE_NATIVE_FPS, in.nativeFps)
                .on(FeatureId.PICTURE_DYNAMIC_CONTRAST, p.dynamicContrast).on(FeatureId.PICTURE_DYNAMIC_BLACK, p.dynamicBlack)
                .on(FeatureId.PICTURE_KEEP_CONTRAST, p.holds ? in.holdsContrast : null);
        r.put(FeatureId.PICTURE_DYNAMIC_BLACK_LEVEL, p.blackLevel).number(FeatureId.PICTURE_BLACK_TUNING, p.blackTuning);
        r.put(FeatureId.PICTURE_LOCAL_CONTRAST, GmpfTables.LOCAL_CONTRAST.token(p.localContrast)).put(FeatureId.PICTURE_NOISE, GmpfTables.NOISE.token(p.noise));
        String curve = curve(p.gamma);
        r.put(FeatureId.PICTURE_GAMMA, curve).put(FeatureId.PICTURE_GAMMA_INDEX, MANUAL.equals(curve) ? GmpfTables.GAMMA_INDEX.token(p.gamma) : null);
        if (curve != null && r.has(FeatureId.PICTURE_GAMMA)) r.b.options(FeatureId.PICTURE_GAMMA, curves(stock, in));
        MenuState read = r.b.build();
        for (FeatureId f : ROWS) {
            boolean own = f == FeatureId.PICTURE_GAMMA_INDEX ? MANUAL.equals(curve) : f != FeatureId.PICTURE_KEEP_CONTRAST || p.holds;
            shown(r, f, (open || read.has(f)) && own && fits(stock, f, in), read.has(f), ok);
        }
    }

    /** The rows that come and go with their own value. */
    private static final FeatureId[] ROWS = {FeatureId.PICTURE_GAMUT, FeatureId.PICTURE_COLOR_OPT, FeatureId.PICTURE_GAMMA, FeatureId.PICTURE_GAMMA_INDEX,
            FeatureId.PICTURE_HDR_MAPPING, FeatureId.PICTURE_LOCAL_CONTRAST, FeatureId.PICTURE_DYNAMIC_CONTRAST, FeatureId.PICTURE_DYNAMIC_BLACK,
            FeatureId.PICTURE_DYNAMIC_BLACK_LEVEL, FeatureId.PICTURE_BLACK_TUNING, FeatureId.PICTURE_KEEP_CONTRAST, FeatureId.PICTURE_NATIVE_FPS,
            FeatureId.PICTURE_NOISE};

    /** {@code there}: the row means something now; {@code read}: its getter answered. */
    private static void shown(Rows r, FeatureId f, boolean there, boolean read, boolean ok) { r.hideIf(f, ok && !there).unread(f, ok && !read); }

    /**
     * Whether a professional row means something for the picture on screen; true for every other row. With the option Same
     * contrast on, its two rows stay under HDR10, so that the one value can be set there too.
     */
    static boolean fits(GmpfStock stock, FeatureId f, Snapshot in) {
        HdrFormat now = HdrFormat.ofHdrType(in.hdr);
        boolean sdr = !stock.hdrHides() || now == null || now == HdrFormat.SDR, hdr10 = now == HdrFormat.HDR10;
        switch (f) {
            case PICTURE_COLOR_OPT: return sdr;
            case PICTURE_LOCAL_CONTRAST:
            case PICTURE_DYNAMIC_CONTRAST: return sdr || hdr10 && in.holdsContrast;
            case PICTURE_HDR_MAPPING: return hdr10;
            case PICTURE_GAMUT: return stock.colorSpaceIn(in.pictureMode);
            case PICTURE_DYNAMIC_BLACK_LEVEL:
            case PICTURE_BLACK_TUNING: return in.pro != null && Boolean.TRUE.equals(in.pro.dynamicBlack);     // they belong to its On
            default: return true;
        }
    }

    /** The curve of a gamma answer, {@link #MANUAL} for one of the numbers, "other" for a curve without a name. */
    private static String curve(Integer gamma) {
        if (gamma == null) return null;
        if (GmpfTables.GAMMA_INDEX.token(gamma) != null) return MANUAL;
        String named = GmpfTables.GAMMA.token(gamma);
        return named != null ? named : gamma >= CURVES ? PictureNow.OTHER : null;
    }

    /** The curves of the signal, as the stock offers them, then Manual; a curve that is set and is none of them comes first. */
    static List<String> curves(GmpfStock stock, Snapshot in) {
        HdrFormat now = HdrFormat.ofHdrType(in.hdr);
        List<String> out = new ArrayList<>();
        if (now == null || now == HdrFormat.SDR) out.add("bt1886");
        else {
            if (now == HdrFormat.HLG) out.add("hlg");
            if (now != HdrFormat.HLG || stock.hlgTakesPq()) out.add("st2084");
        }
        out.add(MANUAL);
        String set = in.pro == null ? null : curve(in.pro.gamma);
        if (set != null && !out.contains(set) && !PictureNow.OTHER.equals(set)) out.add(0, set);
        return out;
    }

    /** "HDMI 1  HDR10": the input and the signal whose values are on the page. */
    private static String inputOf(Snapshot in, Text t) {
        if (in.source == null) return null;
        String from = in.source == Snapshot.HDMI1 ? "HDMI 1" : in.source == Snapshot.HDMI2 ? "HDMI 2" : t.get("pro_src_media_hb");
        HdrFormat f = HdrFormat.ofHdrType(in.hdr);
        return f == null ? from : from + "  " + t.get(f.label);
    }

    /** A switch that only some units have. */
    private static void optional(Rows r, FeatureId f, Boolean value, boolean ok) { r.on(f, value).unread(f, ok && value == null); }

    /** The vendor keeps these for the input on the window, so off HDMI there is nothing to show. */
    private static void hdmi(Rows r, Snapshot in) {
        boolean here = in.onHdmi();
        r.listed(FeatureId.HDMI_RANGE, here, in.hdmiRange, GmpfTables.HDMI_RANGE.token(in.hdmiRange));
        r.listed(FeatureId.HDMI_EDID, here, in.edid, in.edid == null ? null : edid(in.edid));
        r.listed(FeatureId.PICTURE_ASPECT, here, in.aspect, GmpfTables.ASPECT.token(in.aspect));
        r.on(FeatureId.SOUND_EARC, in.earc).unread(FeatureId.SOUND_EARC, in.earc == null);
    }

    /** The stock names 2.0 alone Enhanced, every other answer Compatible (SignalManager). */
    private static String edid(int version) { return version == GmpfTables.EDID.wire("enhanced") ? "enhanced" : "compat"; }

    private static void game(Rows r, GmpfStock stock, Snapshot in, Text t) {
        boolean ok = !in.failed, here = in.onHdmi(), byMode = stock.gameRowsByMode();
        String mode = GmpfTables.GAME_MODE.token(in.shownGameMode());
        if (here) r.put(FeatureId.GAME_MODE, mode != null ? mode : stock.unlisted());
        r.hideIf(FeatureId.GAME_MODE, !(here && in.boost != null));
        if (in.gameOption != null) {
            String speed = stock.speeds().token(stock.speedShown(in.gameOption));
            r.put(FeatureId.GAME_SPEED, speed != null ? speed : stock.unlisted());
        }
        r.hideIf(FeatureId.GAME_SPEED, !(here && in.gameOption != null && (!byMode || "on".equals(mode))));
        r.put(FeatureId.GAME_ALLM, in.allm == null ? null : GmpfTables.ALLM.token(in.allm ? 1 : 0));
        r.hideIf(FeatureId.GAME_ALLM, !(here && in.allm != null && (!byMode || "auto".equals(mode))));
        if (!ok || !r.has(FeatureId.GAME_MODE)) return;
        if (!here) r.b.note(MenuSpec.GAME, t.get("panel_game_hdmi_only"));
    }

    private static void sound(Rows r, GmpfStock stock, Snapshot in, Text t) {
        if (r.has(FeatureId.SOUND_ENHANCEMENT)) enhancement(r, in, t);
        if (stock.tellsSound()) r.b.label(FeatureId.SOUND_MODE, "ai", t.get("sound_ai_sub", t.get(soundName(in.aiSound))));
        if (in.soundEffect != null) {
            String mode = GmpfTables.SOUND_MODE.token(in.soundEffect);
            r.put(FeatureId.SOUND_MODE, mode != null ? mode : stock.unlisted());
        }
        if (r.has(FeatureId.SOUND_EQ)) {
            r.put(FeatureId.SOUND_EQ, in.equalizer != null ? t.get(in.equalizer) : SoundState.dtsStored(in.soundProcess, in.dts) ? t.get("eq_off_dts") : null);
            if (in.failed) r.b.disable(FeatureId.SOUND_EQ);
        }
        r.on(FeatureId.SOUND_LEVELING, in.leveling).unread(FeatureId.SOUND_LEVELING, in.leveling == null);
    }

    /** The enhancement that is stored, as the stock shows it, and why it may not run now. */
    private static void enhancement(Rows r, Snapshot in, Text t) {
        if (in.soundProcess != null) {
            int row = SoundState.enhancementRow(in.soundProcess, in.dts);
            r.put(FeatureId.SOUND_ENHANCEMENT, row < 0 ? "" : GmpfTables.ENHANCEMENTS.get(row));
        }
        if (in.failed) return;
        switch (SoundState.hint(in.soundProcess, in.dts, in.pathReported, in.path, SPEAKER)) {
            case SoundState.HINT_NOT_READY: r.b.note(FeatureId.SOUND_ENHANCEMENT, t.get("sound_output_not_ready", t.get("panel_dts_vx"))); break;
            case SoundState.HINT_SPEAKER_ONLY: r.b.note(FeatureId.SOUND_ENHANCEMENT, t.get("sound_speaker_only", t.get("panel_dts_vx"))); break;
            case SoundState.HINT_UNKNOWN: r.b.note(FeatureId.SOUND_ENHANCEMENT, t.get("sound_unknown_hint")); break;
            default: break;
        }
    }

    /** The name of a sound mode of the vendor, a string resource. */
    static String soundName(int wire) {
        String token = GmpfTables.SOUND_MODE.token(wire);
        switch (token == null ? "" : token) {
            case "ai": return "panel_sound_ai";
            case "movie": return "panel_sound_movie";
            case "music": return "panel_sound_music";
            case "sports": return "panel_sound_sports";
            case "karaoke": return "panel_sound_karaoke";
            default: return "panel_sound_standard";
        }
    }

    /** A row of the stock's picture settings while its page is closed (AI, Performance, a game): why, else null. */
    static Note page(GmpfStock stock, FeatureId f, Snapshot in) {
        return in == null ? null : PictureSettingsRule.blocked(stock.picturePages(), f, in.gameHere(), in.pictureMode, in.hdr);
    }
}
