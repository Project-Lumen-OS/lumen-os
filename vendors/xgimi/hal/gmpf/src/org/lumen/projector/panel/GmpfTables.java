// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.projector.hal.ColorSpace;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The options of the menu and the vendor's value of each, the same on every gmpf projector. The menu sees the tokens only.
 * Picture modes and colour temperatures differ from model to model and are the model's file (picture/PictureModes); the
 * speeds of the game mode differ between the families ({@link GmpfStock#speeds}). Plain Java.
 */
public final class GmpfTables {
    private GmpfTables() {}

    /** The options of one row. */
    static final class Table {
        final FeatureId feature;
        final Map<String, Integer> wires;

        /** Token, value, token, value. */
        Table(FeatureId feature, Object... pairs) {
            this.feature = feature;
            Map<String, Integer> m = new LinkedHashMap<>();
            for (int i = 0; i < pairs.length; i += 2) {
                if (m.put((String) pairs[i], (Integer) pairs[i + 1]) != null) throw new IllegalStateException(feature + " twice " + pairs[i]);
            }
            wires = Collections.unmodifiableMap(m);
        }

        /** The vendor's value of an option, null for a token that this row does not have. */
        Integer wire(String token) { return token == null ? null : wires.get(token); }

        /** The option of a vendor's value, null for a value that this row does not list and for none read. */
        String token(Integer wire) {
            if (wire == null) return null;
            for (Map.Entry<String, Integer> e : wires.entrySet()) if (e.getValue().equals(wire)) return e.getKey();
            return null;
        }
    }

    static final Table MEMC = new Table(FeatureId.PICTURE_MEMC, "off", 0, "low", 1, "medium", 2, "high", 3);
    /** 21:9 and 32:9 (5, 6) are items of the game menu only. */
    static final Table ASPECT = new Table(FeatureId.PICTURE_ASPECT, "auto", 2, "r4_3", 0, "r16_9", 1, "original", 4);
    static final Table HDMI_RANGE = new Table(FeatureId.HDMI_RANGE, "auto", 0, "full", 1, "limited", 2);
    /** HDMI 1.4 and 2.0; the vendor's 2 (auto) and 3 (2.1) are never sent. */
    static final Table EDID = new Table(FeatureId.HDMI_EDID, "compat", 0, "enhanced", 1);
    /** The sound modes that have a table in the amplifier; Standard (20) has none and is never sent. */
    static final Table SOUND_MODE = new Table(FeatureId.SOUND_MODE, "ai", 3, "movie", 1, "music", 2, "sports", 12, "karaoke", 4);
    /** GameState.mode(). */
    static final Table GAME_MODE = new Table(FeatureId.GAME_MODE, "off", 0, "on", 1, "auto", 2);
    /** 1: the game mode follows the signal of the source, 0: the device. */
    static final Table ALLM = new Table(FeatureId.GAME_ALLM, "signal", 1, "device", 0);

    /** switchDispColorSpace, in the stock order. */
    static final Table GAMUT = new Table(FeatureId.PICTURE_GAMUT, "native", 4, "bt2020", 1, "adobe", 7, "p3", 2, "bt709", 3);
    /** The curves of the gamma, and what the stock sends for Manual: 2.2 ({@link #GAMMA_INDEX}). */
    static final Table GAMMA = new Table(FeatureId.PICTURE_GAMMA, "bt1886", 10, "st2084", 11, "hlg", 12, "manual", 4);
    /** A gamma of 1.8 to 2.6 in place of a curve. */
    static final Table GAMMA_INDEX = new Table(FeatureId.PICTURE_GAMMA_INDEX, "g1_8", 0, "g1_9", 1, "g2_0", 2, "g2_1", 3, "g2_2", 4, "g2_3", 5,
            "g2_4", 6, "g2_5", 7, "g2_6", 8);
    static final Table LOCAL_CONTRAST = new Table(FeatureId.PICTURE_LOCAL_CONTRAST, "off", 0, "low", 1, "medium", 2, "high", 3);
    static final Table NOISE = new Table(FeatureId.PICTURE_NOISE, "off", 0, "low", 1, "medium", 2, "high", 3, "auto", 4);
    /** The colours of the colour correction by their place in the vendor's array. */
    static final Table COLORS = new Table(FeatureId.PICTURE_CC_COLOR, "red", 0, "green", 1, "blue", 2, "cyan", 3, "magenta", 4, "yellow", 5, "skin", 6);
    /** The grey levels of the 11-point white balance, in percent. */
    static final Table LEVELS = new Table(FeatureId.PICTURE_WB11_LEVEL, "5", 5, "10", 10, "20", 20, "30", 30, "40", 40, "50", 50, "60", 60, "70", 70,
            "80", 80, "90", 90, "100", 100);

    static final List<Table> ALL = Collections.unmodifiableList(Arrays.asList(MEMC, ASPECT, HDMI_RANGE, EDID, SOUND_MODE, GAME_MODE, ALLM, GAMUT, GAMMA,
            GAMMA_INDEX, LOCAL_CONTRAST, NOISE, COLORS, LEVELS));

    /** The vendor's number of {@code f} stands for an option of a list. */
    static boolean isList(FeatureId f) { return ALL.stream().anyMatch(t -> t.feature == f); }

    /** The sliders of the professional settings in the order of the vendor's values: WbItem, red green blue, HsyType. */
    static final List<FeatureId> GAINS = Collections.unmodifiableList(Arrays.asList(FeatureId.PICTURE_WB2_RED_GAIN, FeatureId.PICTURE_WB2_GREEN_GAIN,
            FeatureId.PICTURE_WB2_BLUE_GAIN, FeatureId.PICTURE_WB2_RED_OFFSET, FeatureId.PICTURE_WB2_GREEN_OFFSET, FeatureId.PICTURE_WB2_BLUE_OFFSET));
    static final List<FeatureId> POINT = Collections.unmodifiableList(Arrays.asList(FeatureId.PICTURE_WB11_RED, FeatureId.PICTURE_WB11_GREEN,
            FeatureId.PICTURE_WB11_BLUE));
    static final List<FeatureId> CORRECTION = Collections.unmodifiableList(Arrays.asList(FeatureId.PICTURE_CC_HUE, FeatureId.PICTURE_CC_SATURATION,
            FeatureId.PICTURE_CC_LIGHTNESS));

    /** The options of the sound enhancement in the order of SoundProfiles.ORDER. */
    static final List<String> ENHANCEMENTS = Collections.unmodifiableList(Arrays.asList("harman", "dts_vx"));

    /** The light levels that the vendor takes; the step above them in the menu is Boost and never sent as a level. */
    static final int LIGHT_MIN = 1, LIGHT_MAX = 10;
    /** The picture sliders, also the professional ones. */
    static final int PQ_MIN = 0, PQ_MAX = 100;

    /** The vendor's colour space of an option, null for a token that is none. */
    static ColorSpace colorSpace(String token) {
        Integer wire = GAMUT.wire(token);
        if (wire != null) for (ColorSpace c : ColorSpace.values()) if (c.wire == wire) return c;
        return null;
    }

    /** The motion compensation of a vendor's level, as the menu names it; null for a level that it does not list. */
    public static String memcToken(int level) { return MEMC.token(level); }
}
