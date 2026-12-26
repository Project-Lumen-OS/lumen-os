// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.ProjectorFeatures.Confirm;

/** The question before power saving goes on or off, which the stock asks the first time each way only (MoreRepository.setEcoMode). */
public final class EcoQuestion {
    private EcoQuestion() {}

    public static Confirm of(boolean on) {
        return on ? new Confirm("eco_on_title", "eco_on_msg", "eco_turn_on") : new Confirm("eco_off_title", "eco_off_msg", "eco_turn_off");
    }

    /** The preference of the menu that is true once the user has said yes to it. */
    public static String answered(boolean on) { return on ? "eco_on_confirmed" : "eco_off_confirmed"; }
}
