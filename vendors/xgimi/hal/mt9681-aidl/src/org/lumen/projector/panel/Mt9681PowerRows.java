// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.projector.geometry.GeometrySequences;
import org.lumen.projector.hal.HalToggle;

/**
 * Power On Auto Boot (stock 通电自动开机, General, Advanced, Power on/off): GmFactoryManager 37 read with the menu, 36
 * written only when the user flips the row (stock newsettings HideRepository.setElectrify).
 */
final class Mt9681PowerRows extends Mt9681Rows {
    Mt9681PowerRows(RowsEnv env) {
        super(env);
        toggle(FeatureId.POWER_ON_AC)
                .reads(() -> env.geometry.get(HalToggle.POWER_ON_AC))
                .sets(want -> GeometrySequences.toggle(env.geometry, HalToggle.POWER_ON_AC, want));
    }
}
