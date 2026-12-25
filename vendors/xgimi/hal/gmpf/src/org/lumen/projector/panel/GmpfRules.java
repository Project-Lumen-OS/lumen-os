// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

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

import java.util.Collections;
import java.util.Set;

/**
 * What the menu of every gmpf projector shows for what was read, in one place for both families: a row that the unit does not
 * have shows nothing, a row whose value could not be read or belongs to an HDMI input that is not on screen is hidden, never
 * empty. What a stock makes different is its {@link GmpfStock}. Plain Java.
 */
public final class GmpfRules {
    private GmpfRules() {}

    /** The texts of the app by the name of the string resource. */
    interface Text {
        String get(String name, Object... args);
    }

    static final PictureNow UNREAD = pictureNow(null, Collections.emptySet());
    /** The lumens mode that the picture mode Office holds (stock DisplayHelper). */
    private static final int LUMENS_OFFICE = 12;
    /** The confirmed output path of the built-in speaker. */
    static final int SPEAKER = 0;
    private static final FeatureId[] SLIDERS = {FeatureId.PQ_BRIGHTNESS, FeatureId.PQ_CONTRAST, FeatureId.PQ_SATURATION, FeatureId.PQ_SHARPNESS};

    /**
     * What an answer of getPictureMode is on this model. The getter of these vendors answers the game picture itself while
     * it runs, and none has a list of its own for Dolby Vision. {@code users}: the ids of the user's modes.
     */
    public static PictureNow pictureNow(Integer raw, Set<Integer> users) {
        return PictureNow.of(raw, false, PictureModes.model()::mode, users, null);
    }

    /** A state of the rows of one unit: what is said about another row stays out. */
    private static final class Rows {
        final MenuState.Builder b = MenuState.builder();
        private final Set<FeatureId> here;

        Rows(Set<FeatureId> here) { this.here = here; }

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

        /** The option of a list, hidden without one. */
        Rows listed(FeatureId f, String token) { return put(f, token).hideIf(f, token == null); }
    }

    /** {@code in.failed}: the vendor did not answer, only what the app keeps is shown. */
    static MenuState state(GmpfStock stock, Snapshot in, Text t) {
        Rows r = new Rows(stock.features());
        r.b.hdr(HdrFormat.ofHdrType(in.hdr));
        r.b.tile(FeatureId.INPUT, in.failed ? null : input(in, t));
        r.on(FeatureId.EYE, in.eye).put(FeatureId.EYE_ELDER_COLOR, in.elderColor)
                .hideIf(FeatureId.EYE_ELDER_COLOR, !in.failed && in.elderColor == null);
        r.on(FeatureId.POWER_ON_AC, in.powerOnAc).put(FeatureId.SETTINGS_TEMPERATURE, TemperatureText.of(in.temperature));
        geometry(r, in);
        picture(r, stock, in, t);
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
        for (int i = 0; i < SLIDERS.length; i++) r.number(SLIDERS[i], in.pq[i]).hideIf(SLIDERS[i], ok && in.pq[i] == null);
        if (in.lumensMode != null) {
            String now = modes.token(FeatureId.PICTURE_COLOR_TEMP, in.lumensMode);
            r.put(FeatureId.PICTURE_COLOR_TEMP, now != null ? now : stock.unlisted());
            if (in.lumensMode == LUMENS_OFFICE && stock.officeColorTemp() != null) {
                r.b.placeholder(FeatureId.PICTURE_COLOR_TEMP, t.get(stock.officeColorTemp()));
            }
        }
        r.hideIf(FeatureId.PICTURE_COLOR_TEMP, ok && in.lumensMode == null);
        String memc = GmpfTables.MEMC.token(in.memc);
        r.put(FeatureId.PICTURE_MEMC, memc).hideIf(FeatureId.PICTURE_MEMC, ok && memc == null);
        optional(r, FeatureId.PICTURE_AI_CONTRAST, in.aiContrast, ok);
        optional(r, FeatureId.PICTURE_SUPER_RES, in.superRes, ok);
        optional(r, FeatureId.PICTURE_DBLE_OFF_3D, in.dbleOff3d, ok);
        optional(r, FeatureId.PICTURE_NATIVE_FPS_OFF_3D, in.nativeFpsOff3d, ok);
        optional(r, FeatureId.PICTURE_ANTI_RBE, in.antiRbe, ok);
        r.on(FeatureId.PICTURE_ULTRA120, !ok ? null : in.ultra120 != null ? in.ultra120 : Boolean.valueOf(in.storedUltra120));
        ThreeDMode m = ThreeDMode.read(in.format3d, in.to2d);
        r.put(FeatureId.PICTURE_3D, m == null ? null : m.token);
        r.put(FeatureId.PICTURE_CUSTOM_BASE, modes.token(FeatureId.PICTURE_CUSTOM_BASE, in.customBase));
    }

    /** A switch that is hidden while its getter fails. */
    private static void optional(Rows r, FeatureId f, Boolean value, boolean ok) { r.on(f, value).hideIf(f, ok && value == null); }

    /** The vendor keeps these for the input on the window, so off HDMI there is nothing to show. */
    private static void hdmi(Rows r, Snapshot in) {
        boolean here = in.onHdmi();
        r.listed(FeatureId.HDMI_RANGE, here ? GmpfTables.HDMI_RANGE.token(in.hdmiRange) : null);
        r.listed(FeatureId.HDMI_EDID, here && in.edid != null ? edid(in.edid) : null);
        r.listed(FeatureId.PICTURE_ASPECT, here ? GmpfTables.ASPECT.token(in.aspect) : null);
        r.on(FeatureId.SOUND_EARC, in.earc).hideIf(FeatureId.SOUND_EARC, in.earc == null);
    }

    /** The stock names 2.0 alone Enhanced, every other answer Compatible (SignalManager). */
    private static String edid(int version) { return version == GmpfTables.EDID.wire("enhanced") ? "enhanced" : "compat"; }

    private static void game(Rows r, GmpfStock stock, Snapshot in, Text t) {
        boolean ok = !in.failed, here = in.onHdmi(), byMode = stock.gameRowsByMode();
        String mode = GmpfTables.GAME_MODE.token(in.shownGameMode());
        if (here) r.put(FeatureId.GAME_MODE, mode != null ? mode : stock.unlisted());
        r.hideIf(FeatureId.GAME_MODE, !(here && in.boost != null));
        if (in.gameOption != null) {
            String speed = stock.speeds().token(stock.speedShown(in.pendingSpeed != null ? in.pendingSpeed : in.gameOption));
            r.put(FeatureId.GAME_SPEED, speed != null ? speed : stock.unlisted());
        }
        r.hideIf(FeatureId.GAME_SPEED, !(here && in.gameOption != null && (!byMode || "on".equals(mode))));
        r.put(FeatureId.GAME_ALLM, in.allm == null ? null : GmpfTables.ALLM.token(in.allm ? 1 : 0));
        r.hideIf(FeatureId.GAME_ALLM, !(here && in.allm != null && (!byMode || "auto".equals(mode))));
        if (!ok || !r.has(FeatureId.GAME_MODE)) return;
        if (!here) r.b.note(MenuSpec.GAME, t.get("panel_game_hdmi_only"));
        r.b.tile(MenuSpec.GAME, !here ? t.get("panel_tile_hdmi_only") : mode == null ? null : t.get(gameName(mode)));
    }

    private static String gameName(String mode) {
        return "on".equals(mode) ? "lumen_m_panel_on" : "auto".equals(mode) ? "lumen_m_panel_auto" : "lumen_m_panel_off";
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
        r.on(FeatureId.SOUND_LEVELING, in.leveling).hideIf(FeatureId.SOUND_LEVELING, in.leveling == null);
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

    /** "HDMI 1  ·  HDR10" for the tile of the inputs; Dolby Vision has no name of its own there. */
    private static String input(Snapshot in, Text t) {
        String from = in.source == null ? null : in.source == Snapshot.HDMI1 ? t.get("panel_src_hdmi1")
                : in.source == Snapshot.HDMI2 ? t.get("panel_src_hdmi2") : t.get("panel_src_android");
        HdrFormat f = HdrFormat.ofHdrType(in.hdr);
        String signal = f == null ? null : signal(f);
        return from == null ? signal == null ? "" : signal : signal == null ? from : from + "  \u00b7  " + signal;
    }

    private static String signal(HdrFormat f) {
        switch (f) {
            case SDR: return "SDR";
            case HDR10: return "HDR10";
            case HDR10_PLUS: return "HDR10+";
            case HLG: return "HLG";
            case HDR_VIVID: return "HDR Vivid";
            default: return "HDR";
        }
    }

    /** A row of the stock's picture settings while its page is closed (AI, Performance, a game): why, else null. */
    static Note page(GmpfStock stock, FeatureId f, Snapshot in) {
        return in == null ? null : PictureSettingsRule.blocked(stock.picturePages(), f, in.gameRuns, in.pictureMode, in.hdr);
    }
}
