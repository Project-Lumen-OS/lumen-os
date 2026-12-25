// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Result;

import java.util.function.Consumer;

/** Projection mode (Auto, table, ceiling) and the rear switch, which keeps the auto flip (stock setRearProjection). */
final class Play6ProjectionRows extends Play6Rows {
    private final PlacementRows rows = new PlacementRows(PlacementRows.Question.FLIP, false, false);

    Play6ProjectionRows(Play6Features menu) { super(menu); }

    void set(FeatureId f, String value, boolean confirmed, Consumer<Result> cb) {
        menu.change(f.id + " " + value, cb, (g, g2) -> rows.write(f, value, confirmed, g, g2));
    }
}
