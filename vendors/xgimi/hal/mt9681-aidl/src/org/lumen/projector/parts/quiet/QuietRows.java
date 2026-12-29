// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.quiet;

import org.lumen.menu.FeatureId;
import org.lumen.projector.panel.Mt9681Rows;
import org.lumen.projector.panel.RowsEnv;

/**
 * The quiet mode of the General page on the models whose stock tree has it (stock MoreRepository.setSilentMode: SystemManager
 * 228, nothing else, then the read 229). The vendor changes the fans and the light by itself and keeps the switch.
 */
final class QuietRows extends Mt9681Rows {
    QuietRows(RowsEnv env, QuietGmpf hal) {
        super(env);
        toggle(FeatureId.SETTINGS_QUIET).reads(hal::quiet).sets(want -> {
            hal.quietSet(want);
            return hal.quiet();
        });
    }
}
