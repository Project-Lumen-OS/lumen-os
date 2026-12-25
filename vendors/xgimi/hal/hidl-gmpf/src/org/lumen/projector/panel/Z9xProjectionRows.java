// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Result;

import java.util.function.Consumer;

/** Projection mode (Auto, table, ceiling) and rear projection. */
final class Z9xProjectionRows extends Z9xRows {
    /** The rear switch of this stock ends the auto flip too; to the ceiling = the push-pull screen off. */
    private final PlacementRows rows = new PlacementRows(PlacementRows.Question.FLIP_OR_CEILING, true, true);

    Z9xProjectionRows(HidlFeatures menu) { super(menu); }

    @Override boolean set(FeatureId f, String v, boolean confirmed, Consumer<Result> cb) {
        if (!PlacementRows.has(f)) return false;
        write(f.id + " " + v, (g, g2) -> rows.write(f, v, confirmed, g, g2), cb);
        return true;
    }
}
