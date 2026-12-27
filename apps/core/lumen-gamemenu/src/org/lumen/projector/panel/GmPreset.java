// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.projector.R;

import java.util.EnumMap;
import java.util.Map;

/** The three presets over the dock. */
enum GmPreset implements GmSpot {
    COMPETE(R.string.lumen_gm_preset_compete, R.drawable.lumen_gm_ic_zap, 1, 1, 1, 1, 1, null, 1),
    BALANCE(R.string.lumen_gm_preset_balance, R.drawable.lumen_gm_ic_sliders, 0, 0, 1, 0, 0, 0, 0),
    STORY(R.string.lumen_gm_preset_story, R.drawable.lumen_gm_ic_film, 0, 0, 0, 2, 0, 1, 2);

    static final int COUNT = values().length;

    final int title;
    private final int icon;
    /** What it sets; an item that is not here keeps its value. */
    final Map<GmItem, Integer> values = new EnumMap<>(GmItem.class);

    GmPreset(int title, int icon, int speed, int vrr, int highFrameRate, int picture, int darkScenes, Integer superResolution, int sound) {
        this.title = title;
        this.icon = icon;
        values.put(GmItem.LAT, speed);
        values.put(GmItem.VRR, vrr);
        values.put(GmItem.HFR, highFrameRate);
        values.put(GmItem.PIC, picture);
        values.put(GmItem.DARK, darkScenes);
        if (superResolution != null) values.put(GmItem.SR, superResolution);
        values.put(GmItem.SND, sound);
    }

    @Override public int icon() { return icon; }
}
