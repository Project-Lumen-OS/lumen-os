// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;

/** Projection mode (Auto, table, ceiling) and rear projection, which keeps the auto flip (stock setRearProjection). */
final class HbProjectionRows extends HbRows {
    /** Never asks (the stock asks before the ceiling: not yet here); to the ceiling = the push-pull screen off. */
    private final PlacementRows rows = new PlacementRows(PlacementRows.Question.NONE, false, true);

    HbProjectionRows(AidlMenuFeatures menu) { super(menu); }

    @Override
    String writeHal(FeatureId feature, String value, boolean on, GmpfClient g, Gmpf2Client g2) throws Exception {
        if (!PlacementRows.has(feature)) return OTHER;
        Result no = rows.write(feature, value, true, g, g2);
        return no == null ? null : no.reason;
    }
}
