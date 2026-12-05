// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;

import static org.lumen.menu.utils.MenuValues.onOff;
import static org.lumen.menu.utils.MenuValues.read;

/**
 * The General page's vendor switches: high altitude mode on the models whose stock tree has it (stock
 * MoreRepository.setHighAltitudeMode: SystemManager 226, nothing else, then the read 227).
 */
final class X50SystemRows extends X50Rows {
    X50SystemRows(X50RowsEnv env) { super(env); }

    void readRows(MenuState.Builder b) {
        if (features.contains(FeatureId.SETTINGS_HIGH_ALTITUDE)) {
            read(b, x -> x.on(FeatureId.SETTINGS_HIGH_ALTITUDE, hal.highAltitude()));
        }
    }

    @Override Result set(FeatureId feature, String value) throws Exception {
        if (FeatureId.SETTINGS_HIGH_ALTITUDE != feature) return null;
        boolean want = onOff(value);
        hal.highAltitudeSet(want);
        return check(hal.highAltitude() == want);
    }
}
