// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.projector.hal.Sequences;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;

import org.lumen.projector.geometry.Placement;

import static org.lumen.menu.utils.MenuValues.onOff;
import static org.lumen.menu.utils.MenuValues.read;

/** Projection: auto, table, ceiling and rear, with the stock placement sequences. */
final class Mt9681ProjectionRows extends Mt9681Rows {
    Mt9681ProjectionRows(RowsEnv env) { super(env); }

    public void readRows(MenuState.Builder b) {
        // a model without the projection rows (ModelMenu absent: the Dangbei G0153 opens its own app) is never asked
        if (!features.contains(FeatureId.PROJECTION_MODE) && !features.contains(FeatureId.PROJECTION_REAR)) return;
        read(b, x -> {
            int put = hal.putMode();
            x.put(FeatureId.PROJECTION_MODE, Placement.token(put, hal.autoReverse()));
            x.on(FeatureId.PROJECTION_REAR, Placement.rearShown(put));
        });
    }

    @Override public Result set(FeatureId feature, String value) throws Exception {
        switch (feature) {
            case PROJECTION_MODE: {
                Placement want = Placement.of(value);
                if (want == null) throw new IllegalArgumentException("projection " + value);
                if (want == Placement.AUTO) return check(Sequences.autoTurn(hal, true, host::pause));
                if (want == Placement.DESK) return check(!Placement.isCeiling(Sequences.placement(hal, false)));
                int back = Sequences.ceilingNeedsConfirm(hal.putMode()) ? Sequences.ceilingConfirmed(hal) : Sequences.placement(hal, true);
                return check(Placement.isCeiling(back));
            }
            case PROJECTION_REAR: {
                boolean want = onOff(value);
                return check(Placement.isRear(Sequences.rear(hal, want)) == want);
            }
            default:
                return null;
        }
    }
}
