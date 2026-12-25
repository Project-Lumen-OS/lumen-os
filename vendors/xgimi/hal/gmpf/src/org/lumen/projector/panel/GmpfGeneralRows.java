// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.power.LampOffHal;

import java.util.function.Consumer;

/** Eye protection, Power on with the mains, and the light off with Android awake. */
final class GmpfGeneralRows extends GmpfRows {
    GmpfGeneralRows(GmpfFeatures menu) { super(menu); }

    @Override boolean set(FeatureId f, String v, boolean confirmed, Consumer<Result> cb) {
        final boolean on = "on".equals(v);
        if (!on && !"off".equals(v)) return false;
        switch (f) {
            case EYE:
                menu.write(f, "eye protection " + v, (g, g2) -> {
                    if (!g.setEyeProtection(on)) throw new IllegalStateException("the vendor said no");
                    return null;
                }, cb);
                return true;
            case POWER_ON_AC:
                menu.write(f, "power on with the mains " + v, (g, g2) -> {
                    g.setPowerOnMode(on);
                    return g.getPowerOnMode() == on ? null : Result.failed(null);
                }, cb);
                return true;
            default:
                return false;
        }
    }

    @Override boolean run(FeatureId a, Consumer<Result> cb) {
        if (a != FeatureId.LAMP_OFF) return false;
        LampOffHal.get(app).run(cb);
        return true;
    }
}
