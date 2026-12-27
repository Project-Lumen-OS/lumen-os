// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.jmgo.tv.TvKey;
import org.lumen.jmgo.tv.TvPicture;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.PictureNow;
import org.lumen.menu.ResultKind;
import org.lumen.projector.picture.PictureModes;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The picture rows of a JMGO projector over the TV service of its chip ({@link TvPicture}): what a row is called there, what its options are in the
 * service's numbers, and which rows the stock has in the picture mode of now. The values belong to that mode, so a write asks for it once more. A row
 * that never had a value is not there; one that had one and gets none now stays without it. One worker thread.
 */
final class JmgoPicture {
    /** The options of a choice, for the numbers of the service from 0, those of the gamma from 1. */
    private static final List<String> LEVELS = Arrays.asList("off", "low", "medium", "high"), GAMMA = Arrays.asList("low", "medium", "high"),
            SWITCH = Arrays.asList("off", "on");
    /** The colour space, where the service also counts what this projector has no option for. Soft comes with the automatic one. */
    private static final Map<Integer, String> GAMUTS = Map.of(0, "auto", 1, "native", 3, "srgb", 6, "p3", 7, "bt709");
    /** The colours as the menu orders them, each with its hue and its saturation. */
    private static final List<String> COLORS = Arrays.asList("red", "green", "blue", "cyan", "magenta", "yellow", "skin");
    private static final TvKey[] HUES = {TvKey.HUE_RED, TvKey.HUE_GREEN, TvKey.HUE_BLUE, TvKey.HUE_CYAN, TvKey.HUE_MAGENTA, TvKey.HUE_YELLOW, TvKey.HUE_SKIN},
            SATURATIONS = {TvKey.SATURATION_RED, TvKey.SATURATION_GREEN, TvKey.SATURATION_BLUE, TvKey.SATURATION_CYAN, TvKey.SATURATION_MAGENTA,
                    TvKey.SATURATION_YELLOW, TvKey.SATURATION_SKIN};
    /** The stock's bright mode. Lumen shows its name when it finds it, and does not offer it. */
    private static final int PERFORMANCE = 4;

    /** One write for each: the setting of the service. */
    private static final Map<FeatureId, TvKey> PLAIN = new EnumMap<>(FeatureId.class);
    static {
        PLAIN.put(FeatureId.PQ_BRIGHTNESS, TvKey.BRIGHTNESS);
        PLAIN.put(FeatureId.PQ_CONTRAST, TvKey.CONTRAST);
        PLAIN.put(FeatureId.PQ_SATURATION, TvKey.SATURATION);
        PLAIN.put(FeatureId.PQ_SHARPNESS, TvKey.SHARPNESS);
        PLAIN.put(FeatureId.PICTURE_COLOR_TEMP, TvKey.COLOR_TEMP);
        PLAIN.put(FeatureId.PICTURE_MEMC, TvKey.MOTION);
        PLAIN.put(FeatureId.PICTURE_GAMUT, TvKey.GAMUT);
        PLAIN.put(FeatureId.PICTURE_GAMMA_INDEX, TvKey.GAMMA);
        PLAIN.put(FeatureId.PICTURE_LOCAL_CONTRAST, TvKey.LOCAL_CONTRAST);
        PLAIN.put(FeatureId.PICTURE_DYNAMIC_CONTRAST, TvKey.DYNAMIC_CONTRAST);
        PLAIN.put(FeatureId.PICTURE_AI_CONTRAST, TvKey.AI_CONTRAST);
        PLAIN.put(FeatureId.PICTURE_SUPER_RES, TvKey.SUPER_RES);
        PLAIN.put(FeatureId.PICTURE_NOISE, TvKey.NOISE);
        PLAIN.put(FeatureId.PICTURE_HDR_AUTO, TvKey.HDR);
    }

    static final Set<FeatureId> ROWS = Collections.unmodifiableSet(EnumSet.of(FeatureId.PICTURE_MODE, FeatureId.PICTURE_SETTINGS, FeatureId.PICTURE_PQ,
            FeatureId.PICTURE_COLOR_TEMP, FeatureId.PICTURE_MEMC, FeatureId.PICTURE_GAMUT, FeatureId.PICTURE_CC, FeatureId.PICTURE_CC_COLOR,
            FeatureId.PICTURE_CC_HUE, FeatureId.PICTURE_CC_SATURATION, FeatureId.PICTURE_GAMMA_INDEX, FeatureId.PICTURE_LOCAL_CONTRAST, FeatureId.PICTURE_DYNAMIC_CONTRAST,
            FeatureId.PICTURE_AI_CONTRAST, FeatureId.PICTURE_NOISE, FeatureId.PICTURE_SUPER_RES, FeatureId.PICTURE_HDR_AUTO, FeatureId.PICTURE_RESET, FeatureId.PICTURE_DV_SCREEN, FeatureId.PICTURE_DV_SCREEN_SIZE,
            FeatureId.PICTURE_DV_SCREEN_GAIN));
    /** What the stock closes in Office, which shows the picture of a computer as it comes. */
    private static final Set<FeatureId> NOT_IN_OFFICE = EnumSet.of(FeatureId.PQ_SHARPNESS, FeatureId.PICTURE_NOISE, FeatureId.PICTURE_LOCAL_CONTRAST,
            FeatureId.PICTURE_DYNAMIC_CONTRAST, FeatureId.PICTURE_MEMC);
    /** The only rows that the stock has while Dolby Vision plays, and the ones that it has only then. */
    private static final Set<FeatureId> IN_DOLBY = EnumSet.of(FeatureId.PICTURE_MODE, FeatureId.PICTURE_SETTINGS, FeatureId.PICTURE_MEMC,
            FeatureId.PICTURE_DV_SCREEN, FeatureId.PICTURE_DV_SCREEN_SIZE, FeatureId.PICTURE_DV_SCREEN_GAIN);
    private static final Set<FeatureId> ONLY_DOLBY = EnumSet.of(FeatureId.PICTURE_DV_SCREEN, FeatureId.PICTURE_DV_SCREEN_SIZE, FeatureId.PICTURE_DV_SCREEN_GAIN);

    private final TvPicture tv;
    /** The colour that the two sliders of the colour page are for: the choice of the page, no setting of the projector. */
    private int color;
    /** The picture mode of the last read that got one: it says which rows are there while the service does not answer. */
    private Integer last;
    /** The rows that have had a value since the start of the app. */
    private final Set<FeatureId> answered = EnumSet.noneOf(FeatureId.class);

    JmgoPicture(TvPicture tv) { this.tv = tv; }

    /** Whether the stock has {@code f} (a slider by itself) in the picture mode {@code mode}. */
    private static boolean open(FeatureId f, int mode) {
        if (TvPicture.dolby(mode)) return IN_DOLBY.contains(f);
        if (ONLY_DOLBY.contains(f) || mode == TvPicture.OFFICE && NOT_IN_OFFICE.contains(f)) return false;
        return f != FeatureId.PICTURE_RESET || TvKey.RESET.values.contains(mode);
    }

    /** The rows as they are now. */
    MenuState read() {
        MenuState.Builder b = MenuState.builder();
        Integer now = tv.read(TvKey.PICTURE_MODE);
        boolean gone = now == null;                                    // then nothing more is asked
        if (!gone) last = now;
        if (last == null) {
            for (FeatureId f : ROWS) b.hide(f);
            return b.build();
        }
        int mode = last;
        for (FeatureId f : ROWS) b.hideIf(f, !open(f, mode));
        b.put(FeatureId.PICTURE_MODE, gone ? null : modeToken(mode)).options(FeatureId.PICTURE_MODE, modes(TvPicture.dolby(mode)));
        for (Map.Entry<FeatureId, TvKey> e : PLAIN.entrySet()) {
            FeatureId f = e.getKey();
            if (open(f, mode)) value(b, f, gone ? null : tv.read(e.getValue()));
            else b.hide(f);
        }
        if (open(FeatureId.PICTURE_CC, mode)) {
            b.put(FeatureId.PICTURE_CC_COLOR, COLORS.get(color));
            value(b, FeatureId.PICTURE_CC_HUE, gone ? null : tv.read(HUES[color]));
            value(b, FeatureId.PICTURE_CC_SATURATION, gone ? null : tv.read(SATURATIONS[color]));
        }
        if (open(FeatureId.PICTURE_DV_SCREEN, mode)) {
            value(b, FeatureId.PICTURE_DV_SCREEN_SIZE, gone ? null : tv.read(TvKey.DOLBY_SIZE));
            value(b, FeatureId.PICTURE_DV_SCREEN_GAIN, gone ? null : tv.read(TvKey.DOLBY_GAIN));
        }
        return b.build();
    }

    private void value(MenuState.Builder b, FeatureId f, Integer wire) {
        if (wire == null) {
            b.hideIf(f, !answered.contains(f));
            return;
        }
        answered.add(f);
        b.put(f, token(f, wire));
    }

    /** The name of the mode for the menu, also of one that it does not offer. */
    private static String modeToken(int mode) {
        String token = PictureModes.model().mode(mode);
        return token != null ? token : mode == PERFORMANCE ? "performance" : PictureNow.OTHER;
    }

    /** The modes that can follow the one of now: those of Dolby Vision while it plays, else the others. */
    private static List<String> modes(boolean dolby) {
        List<String> out = new ArrayList<>();
        for (String t : PictureModes.model().tokens(FeatureId.PICTURE_MODE)) {
            if (TvPicture.dolby(PictureModes.model().wire(FeatureId.PICTURE_MODE, t)) == dolby) out.add(t);
        }
        return out;
    }

    // ================================================================== the numbers of the service

    /** The option for a number of the service. One that no option has is said as it is: something else, or for a slider the number. */
    private static String token(FeatureId f, int wire) {
        String token;
        switch (f) {
            case PICTURE_COLOR_TEMP: token = wire == 0 ? "custom" : PictureModes.model().token(f, wire); break;
            case PICTURE_MEMC: case PICTURE_LOCAL_CONTRAST: case PICTURE_DYNAMIC_CONTRAST: case PICTURE_AI_CONTRAST: case PICTURE_NOISE: token = at(LEVELS, wire); break;
            // the stock calls every number but 2 off
            case PICTURE_SUPER_RES: token = wire == 2 ? "on" : "off"; break;
            case PICTURE_GAMMA_INDEX: token = at(GAMMA, wire - 1); break;
            case PICTURE_HDR_AUTO: token = at(SWITCH, wire); break;
            case PICTURE_GAMUT: token = GAMUTS.get(wire); break;
            default: return Integer.toString(wire);
        }
        return token == null ? PictureNow.OTHER : token;
    }

    private static String at(List<String> options, int i) { return i >= 0 && i < options.size() ? options.get(i) : null; }

    /** The number of the service for an option of {@code f} or a number of its slider. IllegalArgumentException for a word that it does not have. */
    private static int wire(FeatureId f, TvKey key, String value) {
        for (int wire : key.values) if (token(f, wire).equals(value)) return wire;
        throw new IllegalArgumentException(f + " " + value);
    }

    // ================================================================== writes

    /** Writes a row. REFUSED: the picture mode of now does not have it. */
    ResultKind set(FeatureId f, String value) {
        Integer mode = tv.read(TvKey.PICTURE_MODE);
        if (mode == null) return ResultKind.FAILED;
        if (!open(f, mode)) return ResultKind.REFUSED;
        if (f == FeatureId.PICTURE_CC_COLOR) {
            if (!COLORS.contains(value)) return ResultKind.FAILED;
            color = COLORS.indexOf(value);
            return ResultKind.DONE;
        }
        if (f == FeatureId.PICTURE_MODE) {
            Integer to = PictureModes.model().wire(f, value);
            if (to == null) return ResultKind.FAILED;
            return TvPicture.dolby(to) != TvPicture.dolby(mode) ? ResultKind.REFUSED : done(tv.mode(to));
        }
        TvKey plain = PLAIN.get(f);
        if (plain != null) return done(tv.set(plain, wire(f, plain, value)));
        switch (f) {
            case PICTURE_CC_HUE: return done(tv.set(HUES[color], wire(f, HUES[color], value)));
            case PICTURE_CC_SATURATION: return done(tv.set(SATURATIONS[color], wire(f, SATURATIONS[color], value)));
            case PICTURE_DV_SCREEN_SIZE: return done(tv.screen(wire(f, TvKey.DOLBY_SIZE, value), kept(TvKey.DOLBY_GAIN, TvPicture.DOLBY_GAIN)));
            case PICTURE_DV_SCREEN_GAIN: return done(tv.screen(kept(TvKey.DOLBY_SIZE, TvPicture.DOLBY_SIZE), wire(f, TvKey.DOLBY_GAIN, value)));
            default: return ResultKind.REFUSED;
        }
    }

    /** The other one of a pair as the projector has it, or the stock's when it has none. */
    private int kept(TvKey key, int stock) {
        Integer now = tv.read(key);
        return now != null && key.values.contains(now) ? now : stock;
    }

    /** The picture mode of now back to the factory. */
    ResultKind reset() {
        Integer mode = tv.read(TvKey.PICTURE_MODE);
        if (mode == null) return ResultKind.FAILED;
        return open(FeatureId.PICTURE_RESET, mode) ? done(tv.reset()) : ResultKind.REFUSED;
    }

    private static ResultKind done(boolean yes) { return yes ? ResultKind.DONE : ResultKind.FAILED; }
}
