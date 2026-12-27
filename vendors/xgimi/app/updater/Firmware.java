// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import java.util.List;

import org.lumen.fwcopy.FwModel;
import org.lumen.fwcopy.FwSet;

/** The updater on projectors with the firmware of XGIMI: the set of vendors/xgimi/modules/lumen-fwcopy, the one that the installer copied. */
final class Firmware {
    private Firmware() {}

    static final CopiedParts PARTS = new CopiedParts() {
        @Override public List<String> names(String model) {
            FwModel m = FwModel.of(model);
            return m == null ? null : FwSet.updateNames(m);
        }

        @Override public boolean isList(String model, String list) { return FwSet.checkUpdateList(model, list) == null; }

        @Override public boolean isLastList(String model, String list) { return FwSet.checkLastList(model, list) == null; }
    };
}
