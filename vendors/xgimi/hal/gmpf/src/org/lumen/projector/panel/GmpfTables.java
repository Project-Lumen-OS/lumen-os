// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;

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

    static final List<Table> ALL = Collections.unmodifiableList(Arrays.asList(MEMC, ASPECT, HDMI_RANGE, EDID, SOUND_MODE, GAME_MODE, ALLM));

    /** The options of the sound enhancement in the order of SoundProfiles.ORDER. */
    static final List<String> ENHANCEMENTS = Collections.unmodifiableList(Arrays.asList("harman", "dts_vx"));

    /** The light levels that the vendor takes; the step above them in the menu is Boost and never sent as a level. */
    static final int LIGHT_MIN = 1, LIGHT_MAX = 10;
    /** The picture sliders. */
    static final int PQ_MIN = 0, PQ_MAX = 100;

    /** The motion compensation of a vendor's level, as the menu names it; null for a level that it does not list. */
    public static String memcToken(int level) { return MEMC.token(level); }
}
