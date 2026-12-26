// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.geometry.GeometrySequences;
import org.lumen.projector.hal.HalToggle;

import static org.lumen.menu.utils.MenuValues.onOff;
import static org.lumen.menu.utils.MenuValues.read;

/**
 * Power On Auto Boot (stock 通电自动开机, General, Advanced, Power on/off): GmFactoryManager 37 read with the menu, 36
 * written only when the user flips the row (stock newsettings HideRepository.setElectrify, 2026-11-19).
 */
final class Mt9681PowerRows extends Mt9681Rows {
    Mt9681PowerRows(RowsEnv env) { super(env); }

    public void readRows(MenuState.Builder b) {
        if (!features.contains(FeatureId.POWER_ON_AC)) return;
        read(b, x -> x.on(FeatureId.POWER_ON_AC, env.geometry.get(HalToggle.POWER_ON_AC)));
    }

    @Override public Result set(FeatureId feature, String value) throws Exception {
        if (feature != FeatureId.POWER_ON_AC) return null;
        boolean want = onOff(value);
        return check(GeometrySequences.toggle(env.geometry, HalToggle.POWER_ON_AC, want) == want);
    }
}
