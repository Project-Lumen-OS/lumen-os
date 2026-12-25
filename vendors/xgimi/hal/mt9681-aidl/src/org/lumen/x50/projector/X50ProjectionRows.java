// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;

import static org.lumen.menu.utils.MenuValues.onOff;
import static org.lumen.menu.utils.MenuValues.read;
import static org.lumen.x50.projector.X50MenuTokens.*;

/** Projection: auto, table, ceiling and rear, with the stock placement sequences. */
final class X50ProjectionRows extends X50Rows {
    X50ProjectionRows(X50RowsEnv env) { super(env); }

    void readRows(MenuState.Builder b) {
        // a model without the projection rows (ModelMenu absent: the Dangbei G0153 opens its own app) is never asked
        if (!features.contains(FeatureId.PROJECTION_MODE) && !features.contains(FeatureId.PROJECTION_REAR)) return;
        read(b, x -> {
            int put = hal.putMode();
            x.put(FeatureId.PROJECTION_MODE, placementToken(Sequences.shownPlacement(hal.autoReverse(), put)));
            x.on(FeatureId.PROJECTION_REAR, Sequences.isRear(put));
        });
    }

    @Override Result set(FeatureId feature, String value) throws Exception {
        switch (feature) {
            case PROJECTION_MODE: {
                if (PUT_AUTO.equals(value)) return check(Sequences.autoTurn(hal, true, host::pause));
                if (PUT_TABLE.equals(value)) return check(!Sequences.isCeiling(Sequences.placement(hal, false)));
                if (PUT_CEILING.equals(value)) {
                    int put = hal.putMode();
                    int back = Sequences.ceilingNeedsConfirm(put) ? Sequences.ceilingConfirmed(hal) : Sequences.placement(hal, true);
                    return check(Sequences.isCeiling(back));
                }
                throw new IllegalArgumentException("projection " + value);
            }
            case PROJECTION_REAR: {
                boolean want = onOff(value);
                return check(Sequences.isRear(Sequences.rear(hal, want)) == want);
            }
            default:
                return null;
        }
    }
}
