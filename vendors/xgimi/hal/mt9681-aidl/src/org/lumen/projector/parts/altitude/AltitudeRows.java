// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.altitude;

import org.lumen.menu.FeatureId;
import org.lumen.projector.panel.Mt9681Rows;
import org.lumen.projector.panel.RowsEnv;

/**
 * The high altitude mode of the General page on the models whose stock tree has it (stock
 * MoreRepository.setHighAltitudeMode: SystemManager 226, nothing else, then the read 227).
 */
final class AltitudeRows extends Mt9681Rows {
    AltitudeRows(RowsEnv env, AltitudeGmpf hal) {
        super(env);
        toggle(FeatureId.SETTINGS_HIGH_ALTITUDE).reads(hal::highAltitude).sets(want -> {
            hal.highAltitudeSet(want);
            return hal.highAltitude();
        });
    }
}
