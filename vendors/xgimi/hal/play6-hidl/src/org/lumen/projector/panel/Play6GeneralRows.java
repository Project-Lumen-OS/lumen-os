// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.Device;
import org.lumen.projector.hal.Play6Gmpf;
import org.lumen.projector.hal.Play6Gmpf2;
import org.lumen.projector.power.LampOffHal;

import java.util.function.Consumer;

/** Eye protection (152) and power saving. */
final class Play6GeneralRows extends Play6Rows {
    Play6GeneralRows(Play6Features menu) { super(menu); }

    @Override
    String writeHal(FeatureId feature, String value, boolean on, Play6Gmpf g, Play6Gmpf2 g2) throws Exception {
        switch (feature) {
            case EYE: {
                if (!"on".equals(value) && !"off".equals(value)) throw new IllegalArgumentException("eye " + value);
                if (!Device.hasEyeProtection()) return "";                         // no NUI reader: nothing sent
                if (!g.setEyeProtection(on)) throw new IllegalStateException("152 returned false");
                return null;
            }
            default:
                return OTHER;
        }
    }

    /** Power saving (stock eco_mode_switch, IGmpf 327 / 328), battery model only; the vendor changes the light with it. */
    void setEco(boolean on, Consumer<Result> cb) {
        if (!Device.hasBattery()) { refuse(cb, null); return; }
        write("328 power saving " + on, cb, (g, g2) -> { g.setEcoState(on); return null; });
    }

    /** The stock power menu's "Turn off screen" (org.lumen.menu.LampOff, the one rule of every projector). */
    @Override boolean run(FeatureId a, Consumer<Result> cb) {
        if (a != FeatureId.LAMP_OFF) return false;
        LampOffHal.get(app).run(cb);
        return true;
    }
}
