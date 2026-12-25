// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import java.util.Arrays;
import java.util.List;

/**
 * How the row of a feature is made on a model: by its kind and by the options the profile lists. The pages of the menu, the
 * tiles and the keys of the remote all go by this one answer.
 */
public enum RowForm {
    /** A switch: a feature that is on or off, also a choice of exactly those two. */
    SWITCH,
    /** A switch with its modes listed under it while it is on (eye protection that follows or rests). */
    MODES,
    /** Options stepped through in place. */
    STEPS,
    /** The same, and OK opens the whole list (the picture mode). */
    LIST,
    /** Every option as a radio row of the page. */
    RADIOS,
    SLIDER,
    /** One slider for each item of the profile (the picture values). */
    SLIDERS,
    /** It opens a page or a screen, with its short value on the row. */
    OPENS,
    /** It runs something once. */
    RUNS,
    /** It only shows a value. */
    INFO,
    /** Only a line of text: the control stands somewhere else (the light level and its Boost step). */
    HINT,
    /** No row at all: a tile, an entry of a list, a row that stands on another page. */
    NONE;

    /** The value a switch has when it is off. */
    public static final String OFF = "off";
    private static final List<String> OFF_ON = Arrays.asList(OFF, "on");

    public static RowForm of(FeatureId f, MenuProfile p) {
        if (f == FeatureId.PICTURE_CUSTOM_NEW || MenuSpec.onOutputPage(f, p)) return NONE;
        if (f == FeatureId.LAMP || f == FeatureId.BOOST) return HINT;
        switch (f.kind) {
            case TOGGLE: return SWITCH;
            case CHOICE: return choice(f, p.options(f));
            case SLIDER: return f == FeatureId.PICTURE_PQ ? SLIDERS : SLIDER;
            case SCREEN: case PAGE: return OPENS;
            case ACTION: return RUNS;
            case INFO: return INFO;
            default: return NONE;
        }
    }

    private static RowForm choice(FeatureId f, List<String> options) {
        if (f == FeatureId.SOUND_OUTPUT) return OPENS;                  // the outputs have a page of their own
        if (options.equals(OFF_ON)) return SWITCH;
        if (f == FeatureId.EYE && options.size() > 2) return MODES;
        if (f.is(Trait.INLINE_RADIO)) return RADIOS;
        return f == FeatureId.PICTURE_MODE ? LIST : STEPS;
    }

    /** It has the state on or off. */
    public boolean isSwitch() { return this == SWITCH || this == MODES; }

    /** Its value is one of a few options that LEFT and RIGHT step through. */
    public boolean steps() { return this == STEPS || this == LIST; }
}
