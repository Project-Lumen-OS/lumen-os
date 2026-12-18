// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.eyeguard;

import org.lumen.hal.GmpfModel;

/**
 * Which projector this is (pure, no Android types: host-tested). The pair (ro.lumen.device, ro.boot.xgimi.modelname)
 * must be a row of org.lumen.hal.GmpfModel ((g0111, G0111) X50 Ultra, (g0100, G0100) X50 Ultra Max, (g0155, G0155)
 * RS30 Ultra Max, (g0170, G0170) RS30 Ultra, (g0171, G0171) RS30 Pro Flagship, (g0169, G0169) RS30 Ultra Flagship,
 * (g0168, G0168) RS30 Pro Highlight, the TITAN rows) and
 * ro.xgimi.modelname, when set, must name the same model. An image of that family on any other model (the Z9X G0082 reports the same ro.product.device horse_popular,
 * so the product name is never looked at) is FOREIGN: there its eye protection cannot work and the picture stays
 * covered. Any other image leaves the app idle.
 */
final class Device {
    private Device() {}

    static Fit fit(String lumenDevice, String bootModel, String model) {
        if (GmpfModel.of(lumenDevice, bootModel, model) != null) return Fit.OWN;
        return GmpfModel.isFamilyImage(lumenDevice) ? Fit.FOREIGN : Fit.NONE;
    }
}
