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

import static org.lumen.menu.utils.MenuValues.onOff;

/**
 * The rows Projection and Rear projection on every gmpf HAL (the rule: {@link Placement}). The put mode and the auto
 * flip are read right before the question and again before the write, never taken from the menu's last read: with the
 * auto flip on the vendor changes the put mode by itself.
 */
final class PlacementRows {
    /** What this stock asks before the picture turns over; CEILING: only before a projector that stands is hung. */
    enum Question { NONE, CEILING, FLIP, FLIP_OR_CEILING }

    private static final String TAG = "LumenPlacement";

    private final Question question;
    private final boolean rearEndsAuto, pushPullOff;

    /** {@code pushPullOff}: this stock switches the push-pull screen off when the projector goes to the ceiling. */
    PlacementRows(Question question, boolean rearEndsAuto, boolean pushPullOff) {
        this.question = question;
        this.rearEndsAuto = rearEndsAuto;
        this.pushPullOff = pushPullOff;
    }

    static boolean has(FeatureId f) { return FeatureId.PROJECTION_MODE == f || FeatureId.PROJECTION_REAR == f; }

    /** HAL thread: null = done or nothing to do, else the question or the refusal. */
    Result write(FeatureId row, String value, boolean confirmed, GmpfBase<?> g, Gmpf2Base<?> g2) throws Exception {
        PutMode now = g.getPutMode();
        if (now == null) return Result.refused("toast_not_ready", null);
        Placement.Move m = FeatureId.PROJECTION_REAR == row ? Placement.rear(now.wire, onOff(value), rearEndsAuto)
                : choice(value).from(now.wire, g.getAutoReverse());
        if (!confirmed && asks(m)) {
            boolean ceiling = m.toCeiling() && question != Question.FLIP;
            return Result.ask(new Confirm("panel_projection_mode",
                    ceiling ? "panel_proj_confirm_ceiling" : "panel_proj_confirm_flip", "panel_switch"), null);
        }
        if (m.autoFlip != null) g.setAutoReverse(m.autoFlip);
        if (m.putMode != Placement.STAYS) g.setPutMode(PutMode.fromWire(m.putMode));
        if (m.toCeiling() && pushPullOff) {
            try { g2.disablePushPullScreenForCeiling(); } catch (Throwable t) { Log.w(TAG, "push-pull screen off: " + t); }
        }
        Log.i(TAG, m.toString());
        return null;
    }

    private boolean asks(Placement.Move m) {
        switch (question) {
            case NONE: return false;
            case CEILING: return m.toCeiling();
            default: return m.flips();
        }
    }

    private static Placement choice(String value) {
        Placement p = Placement.of(value);
        if (p == null) throw new IllegalArgumentException("projection " + value);
        return p;
    }
}
