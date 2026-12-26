// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.util.Log;

import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Confirm;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.geometry.Placement;
import org.lumen.projector.hal.Gmpf2Base;
import org.lumen.projector.hal.GmpfBase;
import org.lumen.projector.hal.PutMode;

import java.util.function.BooleanSupplier;

import static org.lumen.menu.utils.MenuValues.onOff;

/**
 * The rows Projection and Rear projection on every gmpf HAL (the rule: {@link Placement}). The put mode and the auto
 * flip are read right before the question and again before the write, never taken from the menu's last read: with the
 * auto flip on the vendor changes the put mode by itself.
 *
 * <p>The stock (ProjectionViewModel) asks once: before a projector that stands is hung, where the unit's list has a function that does not work
 * under the ceiling. With the answer goes the end of the push-pull screen. Auto, Table and the rear switch, which leaves the auto flip as it is,
 * change at once.
 */
final class PlacementRows {
    private static final String TAG = "LumenPlacement";

    private final BooleanSupplier asksForCeiling;

    /** {@code asksForCeiling}: the stock of this unit does; asked on the HAL thread. */
    PlacementRows(BooleanSupplier asksForCeiling) { this.asksForCeiling = asksForCeiling; }

    static boolean has(FeatureId f) { return FeatureId.PROJECTION_MODE == f || FeatureId.PROJECTION_REAR == f; }

    /** HAL thread: null = done or nothing to do, else the question or the refusal. */
    Result write(FeatureId row, String value, boolean confirmed, GmpfBase<?> g, Gmpf2Base<?> g2) throws Exception {
        PutMode now = g.getPutMode();
        if (now == null) return Result.refused("toast_not_ready", null);
        Placement.Move m = FeatureId.PROJECTION_REAR == row ? Placement.rear(now.wire, onOff(value))
                : choice(value).from(now.wire, g.getAutoReverse());
        boolean asks = m.toCeiling() && asksForCeiling.getAsBoolean();
        if (asks && !confirmed) return Result.ask(new Confirm("panel_projection_mode", "panel_proj_confirm_ceiling", "panel_switch"), null);
        if (m.autoFlip != null) g.setAutoReverse(m.autoFlip);
        if (m.putMode != Placement.STAYS) g.setPutMode(PutMode.fromWire(m.putMode));
        if (asks) {
            try { g2.disablePushPullScreenForCeiling(); } catch (Throwable t) { Log.w(TAG, "push-pull screen off: " + t); }
        }
        Log.i(TAG, m.toString());
        return null;
    }

    private static Placement choice(String value) {
        Placement p = Placement.of(value);
        if (p == null) throw new IllegalArgumentException("projection " + value);
        return p;
    }
}
