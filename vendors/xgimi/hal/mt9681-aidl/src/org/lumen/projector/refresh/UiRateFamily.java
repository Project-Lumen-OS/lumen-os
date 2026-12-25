// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.refresh;

import android.content.Context;

import org.lumen.core.android.UiRefreshDriver;

/**
 * The stock UI refresh rate on the MT9681 family: the two vendor properties of the stock rule (read in the RS30
 * Flagship stock trees v1.1.42 .. v1.2.11, services.jar DisplayModeDirector and the launcher, 2026-12-17), handed to
 * Lumen Core's driver (lumen-core, org.lumen.core.UiRefresh).
 *
 * <ul>
 * <li>{@link #PROP_FLAG}: the model's xgimimodelname build.prop line "4K at 120 Hz model, the UI supports several
 *     refresh rates, UI high refresh supports 120 fps". The stock trees that have it: G0155, G0169, G0171 (and the
 *     MIRA / AURA 3 models of the 6.18 line, not in Lumen); the model files of the other models, the Z9X, the RS 20, the
 *     HB, the RS30 old line and the Play 6 have none, and their graphics HAL offers 60 Hz only, so the driver never asks
 *     there. Lumen's images carry the line in devices/g0155, g0169 and g0171 image/*_model_prop.txt.</li>
 * <li>{@link #PROP_TIMING}: the real panel timing in Hz, set by the vendor's graphics HAL (stock getprop of a G0171:
 *     120). The stock gives the listed packages 120 Hz only while it reads 120.</li>
 * </ul>
 */
public final class UiRateFamily {
    private UiRateFamily() {}

    public static final String PROP_FLAG = "vendor.xgimi.display.hfr.enable";
    public static final String PROP_TIMING = "vendor.xgimi.display.real_timing_refresh_rate";

    /**
     * Process start of the MT9681 app. {@code transparent}: the packages of this app (menu, panels, tools over a picture)
     * and of the eye cover, whose activities leave the decision to the screen under them. Not in an older image, whose
     * Lumen Core came through the Store: if the watchdog takes that Core back, its notes are gone and nobody there gives
     * the lowest rate back.
     */
    public static void install(Context app, String... transparent) {
        if (org.lumen.privacy.OlderImage.here()) {
            UiRefreshDriver.off(app, "this image is older than the 120 Hz UI");
            return;
        }
        UiRefreshDriver.install(app, PROP_FLAG, PROP_TIMING, transparent);
    }
}
