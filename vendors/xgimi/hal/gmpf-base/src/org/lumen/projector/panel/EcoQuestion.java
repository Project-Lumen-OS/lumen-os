// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Confirm;
import org.lumen.menu.ProjectorFeatures.Note;

/** The question before power saving goes on or off, which the stock asks the first time each way only (MoreRepository.setEcoMode), and what it keeps away. */
public final class EcoQuestion {
    private EcoQuestion() {}

    public static Confirm of(boolean on) {
        return on ? new Confirm("eco_on_title", "eco_on_msg", "eco_turn_on") : new Confirm("eco_off_title", "eco_off_msg", "eco_turn_off");
    }

    /** The preference of the menu that is true once the user has said yes to it. */
    public static String answered(boolean on) { return on ? "eco_on_confirmed" : "eco_off_confirmed"; }

    /**
     * The picture mode Performance is not to be had with power saving (pictureModePerformance, ecoState in every platform file of the stocks); null: it
     * is free. {@code eco} null = not read, which refuses nothing.
     */
    static Note refusal(FeatureId f, String value, Boolean eco) {
        return f == FeatureId.PICTURE_MODE && "performance".equals(value) && Boolean.TRUE.equals(eco) ? Note.titledBy("panel_pm_performance", "eco_blocks_performance") : null;
    }
}
