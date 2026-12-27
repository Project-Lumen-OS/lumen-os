// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Confirm;
import org.lumen.projector.geometry.GeometryHal;
import org.lumen.projector.geometry.GeometrySequences;
import org.lumen.projector.geometry.Placement;

/** Projection: auto, table, ceiling and rear, with the stock placement sequences. */
final class Mt9681ProjectionRows extends Mt9681Rows {
    private final GeometryHal hal;

    Mt9681ProjectionRows(RowsEnv env) {
        super(env);
        hal = env.geometry;
        reads(b -> {
            int put = hal.putMode();
            b.put(FeatureId.PROJECTION_MODE, word(Placement.token(put, hal.autoReverse())));
            b.on(FeatureId.PROJECTION_REAR, Placement.rearShown(put));
        }, FeatureId.PROJECTION_MODE, FeatureId.PROJECTION_REAR);
        row(FeatureId.PROJECTION_MODE, Placement::of).asks(this::question).sends(this::place);
        toggle(FeatureId.PROJECTION_REAR).sets(want -> Placement.isRear(GeometrySequences.rear(hal, want)));
    }

    /** Stock ProjectionViewModel PROJECTION_SETTINGS_HOIST: before the ceiling, unless the projector hangs there. A put mode that was not read is asked. */
    private Confirm question(String word) {
        boolean hangs;
        try {
            hangs = !GeometrySequences.ceilingNeedsConfirm(hal.putMode());
        } catch (Exception e) {
            hangs = false;
        }
        return hangs || !Placement.CEILING.token.equals(word) ? null : new Confirm("ceiling_title", "ceiling_desc", "ceiling_confirm");
    }

    private boolean place(Placement want) throws Exception {
        return switch (want) {
            case AUTO -> GeometrySequences.autoTurn(hal, true, host::pause);
            case DESK -> !Placement.isCeiling(GeometrySequences.placement(hal, false));
            case CEILING -> Placement.isCeiling(GeometrySequences.ceilingNeedsConfirm(hal.putMode()) ? GeometrySequences.ceilingConfirmed(hal)
                    : GeometrySequences.placement(hal, true));
        };
    }
}
