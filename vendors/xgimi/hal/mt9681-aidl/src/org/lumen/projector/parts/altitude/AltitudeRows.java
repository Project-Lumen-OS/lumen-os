// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.altitude;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.panel.Mt9681Rows;
import org.lumen.projector.panel.RowsEnv;

import static org.lumen.menu.utils.MenuValues.onOff;
import static org.lumen.menu.utils.MenuValues.read;

/**
 * The high altitude mode of the General page on the models whose stock tree has it (stock
 * MoreRepository.setHighAltitudeMode: SystemManager 226, nothing else, then the read 227).
 */
final class AltitudeRows extends Mt9681Rows {
    private final AltitudeHal hal;

    AltitudeRows(RowsEnv env, AltitudeHal hal) {
        super(env);
        this.hal = hal;
    }

    @Override public void readRows(MenuState.Builder b) {
        if (features.contains(FeatureId.SETTINGS_HIGH_ALTITUDE)) {
            read(b, x -> x.on(FeatureId.SETTINGS_HIGH_ALTITUDE, hal.highAltitude()));
        }
    }

    @Override public Result set(FeatureId feature, String value) throws Exception {
        if (FeatureId.SETTINGS_HIGH_ALTITUDE != feature) return null;
        boolean want = onOff(value);
        hal.highAltitudeSet(want);
        return check(hal.highAltitude() == want);
    }
}
