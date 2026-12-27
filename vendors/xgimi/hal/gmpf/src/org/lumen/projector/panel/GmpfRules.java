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
    /** What only some units have, or some moments: without an answer the row is not there. */
    private static final List<FeatureId> ONLY_WITH_AN_ANSWER = List.of(FeatureId.SETTINGS_HIGH_ALTITUDE, FeatureId.LAMP_ECO, FeatureId.PQ_BRIGHTNESS, FeatureId.PQ_CONTRAST,
            FeatureId.PQ_SATURATION, FeatureId.PQ_SHARPNESS, FeatureId.PICTURE_COLOR_TEMP, FeatureId.PICTURE_AI_CONTRAST, FeatureId.PICTURE_SUPER_RES,
            FeatureId.PICTURE_DBLE_OFF_3D, FeatureId.PICTURE_NATIVE_FPS_OFF_3D, FeatureId.PICTURE_ANTI_RBE);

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

        /** A switch, a number or the option of a list; null: no value. */
        Rows value(FeatureId f, Object value) { return put(f, value instanceof Boolean on ? (on ? "on" : "off") : value == null ? null : value.toString()); }

        Rows hideIf(FeatureId f, boolean yes) {
            if (has(f)) b.hideIf(f, yes);
            return this;
        }

        /** {@code yes}: the getter of the row did not answer. */
        Rows unread(FeatureId f, boolean yes) { return hideIf(f, yes && !answered.contains(f.id)); }

        /** The option {@code token} of a list for the answer {@code raw}. An answer that the list does not have is none of its options now: the row is not there. */
        Rows listed(GmpfTables.Table t, boolean there, Snapshot in) { return listed(t.feature, there, in.number(t.feature), t.token(in.number(t.feature))); }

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
        in.values().forEach((f, value) -> { if (!(value instanceof int[]) && !GmpfTables.isList(f)) r.value(f, value); });
        for (FeatureId f : ONLY_WITH_AN_ANSWER) r.unread(f, !in.failed && in.value(f) == null);
        r.hideIf(FeatureId.EYE_ELDER_COLOR, !in.failed && in.value(FeatureId.EYE_ELDER_COLOR) == null);
        r.put(FeatureId.SETTINGS_TEMPERATURE, TemperatureText.of(in.temperature));
        geometry(r, in);
        picture(r, stock, in, t);
        professional(r, stock, in, t);
        hdmi(r, in);
        game(r, stock, in, t);
        sound(r, stock, in, t);
        return r.b.source(in.failed ? null : in).build();
    }

    private static void geometry(Rows r, Snapshot in) {
        r.value(FeatureId.KEYSTONE_REALTIME, in.value(FeatureId.KEYSTONE_REALTIME));
        r.put(FeatureId.PROJECTION_MODE, Placement.token(in.putMode, in.autoFlip)).value(FeatureId.PROJECTION_REAR, Placement.rearShown(in.putMode));
    }

    private static void picture(Rows r, GmpfStock stock, Snapshot in, Text t) {
        boolean ok = !in.failed;
        r.put(FeatureId.PICTURE_MODE, in.picture.token);
        if (in.lumensMode != null) {
            String now = PictureModes.model().token(FeatureId.PICTURE_COLOR_TEMP, in.lumensMode);
            r.put(FeatureId.PICTURE_COLOR_TEMP, now != null ? now : stock.unlisted());
            if (in.lumensMode == LUMENS_OFFICE && stock.officeColorTemp() != null) {
                r.b.placeholder(FeatureId.PICTURE_COLOR_TEMP, t.get(stock.officeColorTemp()));
            }
        }
        if (ok) r.listed(GmpfTables.MEMC, true, in);
        r.hideIf(FeatureId.PICTURE_AUTO_SWITCH, ok && !autoSwitchShown(in));
        r.hideIf(FeatureId.PICTURE_DV_SCREEN, ok && !(in.hdr != null && DolbyScreen.shown(in.hdr)));
        hdrScreen(r, in, ok);
        r.hideIf(FeatureId.PICTURE_STYLE_FILTER, !StyleFilter.FILTER.equals(in.value(FeatureId.PICTURE_STYLE_FILTER)));
        ThreeDMode m = ThreeDMode.read(in.format3d, in.to2d);
        r.put(FeatureId.PICTURE_3D, m == null ? null : m.token);
    }

    /** Whether the page of the HDR screen is one of the picture on screen. HLG has none: capacity_hdr_screen is 55 on the T10, the one model with the page. */
    static boolean hdrScreenShown(Integer hdr) { return hdr != null && HdrScreen.shown(hdr, false); }

    private static void hdrScreen(Rows r, Snapshot in, boolean ok) {
        r.hideIf(FeatureId.PICTURE_HDR, ok && !hdrScreenShown(in.hdr));
        if (in.hdrScreen == null || in.pictureMode == null) return;
        int[] sizes = HdrScreen.GMPF.sizes(in.pictureMode);
        if (r.has(FeatureId.PICTURE_HDR_SCREEN_SIZE)) r.b.options(FeatureId.PICTURE_HDR_SCREEN_SIZE, Arrays.stream(sizes).mapToObj(String::valueOf).collect(Collectors.toList()));
        int gain = HdrScreen.gainAllowed(in.pictureMode) ? in.hdrScreen[0] : DolbyScreen.GAIN_DEFAULT, size = in.hdrScreen[1];
        r.value(FeatureId.PICTURE_HDR_SCREEN_SIZE, Arrays.stream(sizes).anyMatch(s -> s == size) ? size : null)
                .value(FeatureId.PICTURE_HDR_SCREEN_GAIN, DolbyScreen.isGain(gain) ? gain : null);
    }

    private static boolean autoSwitchShown(Snapshot in) {
        Boolean on = in.on(FeatureId.PICTURE_AUTO_SWITCH);
        return on != null && in.pictureMode != null && in.hdr != null && AutoSwitch.shown(in.pictureMode, on, in.hdr);
    }

    // ------------------------------------------------------------------ the professional picture settings

    /** The gamma that is a number, not a curve. */
    private static final String MANUAL = "manual";
    /** The first of the vendor's numbers for a curve. */
    private static final int CURVES = 10;

    /** Without a read of them, while the stock keeps their page closed, none is there. */
    private static void professional(Rows r, GmpfStock stock, Snapshot in, Text t) {
        boolean ok = !in.failed, open = in.professional;
        if (stock.namesInput() && open) r.b.note(FeatureId.PICTURE_WB, inputOf(in, t));
        for (FeatureId f : GmpfTables.GAINS) shown(r, f, open, in.value(f) != null, ok);
        r.hideIf(FeatureId.PICTURE_WB2, ok && GmpfTables.GAINS.stream().allMatch(f -> in.value(f) == null));
        int[] point = in.numbers(FeatureId.PICTURE_WB11);
        if (point != null) {
            r.put(FeatureId.PICTURE_WB11_LEVEL, GmpfTables.LEVELS.token(point[0]));
            for (int i = 0; i < GmpfTables.POINT.size(); i++) r.value(GmpfTables.POINT.get(i), point[i + 1]);
        }
        r.hideIf(FeatureId.PICTURE_WB11, ok && point == null);
        boolean colors = GmpfTables.CORRECTION.stream().allMatch(f -> in.value(f) != null);
        if (colors) {
            r.put(FeatureId.PICTURE_CC_COLOR, GmpfTables.COLORS.token(in.color));
            for (FeatureId f : GmpfTables.CORRECTION) r.value(f, in.numbers(f)[in.color]);
        }
        r.hideIf(FeatureId.PICTURE_CC, ok && !colors);
        Integer gamut = in.number(FeatureId.PICTURE_GAMUT), gamma = in.number(FeatureId.PICTURE_GAMMA);
        String space = GmpfTables.GAMUT.token(gamut), curve = curve(gamma);
        r.put(FeatureId.PICTURE_GAMUT, gamut == null ? null : space != null ? space : "");
        r.put(FeatureId.PICTURE_LOCAL_CONTRAST, GmpfTables.LOCAL_CONTRAST.token(in.number(FeatureId.PICTURE_LOCAL_CONTRAST)));
        r.put(FeatureId.PICTURE_NOISE, GmpfTables.NOISE.token(in.number(FeatureId.PICTURE_NOISE)));
        if (in.canHoldContrast) r.value(FeatureId.PICTURE_KEEP_CONTRAST, in.holdsContrast);
        r.put(FeatureId.PICTURE_GAMMA, curve).put(FeatureId.PICTURE_GAMMA_INDEX, MANUAL.equals(curve) ? GmpfTables.GAMMA_INDEX.token(gamma) : null);
        if (curve != null && r.has(FeatureId.PICTURE_GAMMA)) r.b.options(FeatureId.PICTURE_GAMMA, curves(stock, in));
        MenuState read = r.b.build();
        for (FeatureId f : ROWS) {
            boolean own = f == FeatureId.PICTURE_GAMMA_INDEX ? MANUAL.equals(curve) : f != FeatureId.PICTURE_KEEP_CONTRAST || in.canHoldContrast;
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
            case PICTURE_BLACK_TUNING: return Boolean.TRUE.equals(in.on(FeatureId.PICTURE_DYNAMIC_BLACK));     // they belong to its On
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
        String set = curve(in.number(FeatureId.PICTURE_GAMMA));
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

    /** The vendor keeps these for the input on the window, so off HDMI there is nothing to show. */
    private static void hdmi(Rows r, Snapshot in) {
        boolean here = in.onHdmi();
        r.listed(GmpfTables.HDMI_RANGE, here, in).listed(GmpfTables.ASPECT, here, in);
        Integer edid = in.number(FeatureId.HDMI_EDID);
        r.listed(FeatureId.HDMI_EDID, here, edid, edid == null ? null : edid(edid));
        r.unread(FeatureId.SOUND_EARC, in.value(FeatureId.SOUND_EARC) == null);
    }

    /** The stock names 2.0 alone Enhanced, every other answer Compatible (SignalManager). */
    private static String edid(int version) { return version == GmpfTables.EDID.wire("enhanced") ? "enhanced" : "compat"; }

    private static void game(Rows r, GmpfStock stock, Snapshot in, Text t) {
        boolean ok = !in.failed, here = in.onHdmi(), byMode = stock.gameRowsByMode();
        String mode = GmpfTables.GAME_MODE.token(in.shownGameMode());
        if (here) r.put(FeatureId.GAME_MODE, mode != null ? mode : stock.unlisted());
        r.hideIf(FeatureId.GAME_MODE, !(here && in.value(FeatureId.BOOST) != null));
        if (in.gameOption != null) {
            String speed = stock.speeds().token(stock.speedShown(in.gameOption));
            r.put(FeatureId.GAME_SPEED, speed != null ? speed : stock.unlisted());
        }
        r.hideIf(FeatureId.GAME_SPEED, !(here && in.gameOption != null && (!byMode || "on".equals(mode))));
        Integer allm = in.number(FeatureId.GAME_ALLM);
        r.put(FeatureId.GAME_ALLM, GmpfTables.ALLM.token(allm));
        r.hideIf(FeatureId.GAME_ALLM, !(here && allm != null && (!byMode || "auto".equals(mode))));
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
        r.unread(FeatureId.SOUND_LEVELING, in.value(FeatureId.SOUND_LEVELING) == null);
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
