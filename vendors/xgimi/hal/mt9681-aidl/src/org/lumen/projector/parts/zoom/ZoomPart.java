// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.zoom;

import android.content.Context;
import android.util.Log;

import org.lumen.menu.FeatureId;
import org.lumen.menu.LensPulse;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.projector.Mt9681Part;
import org.lumen.projector.R;
import org.lumen.projector.eye.EyeCover;
import org.lumen.projector.geometry.CardVendor;
import org.lumen.projector.geometry.Mt9681Card;
import org.lumen.projector.geometry.OwedCalls;
import org.lumen.projector.geometry.ShiftIo;
import org.lumen.projector.geometry.ZoomIo;
import org.lumen.projector.geometry.ZoomSteps;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.model.Unit;
import org.lumen.projector.panel.MenuHost;
import org.lumen.projector.panel.ZoomKind;
import org.lumen.projector.panel.ZoomPanel;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** The zoom and the lens shift: one screen with two pages, and the shift also as a page of its own where the stock has one. A held gear resets, as the stock's MENU, and a short one switches small steps of the lens, which the stock does not have. */
public final class ZoomPart implements Mt9681Part {
    /** Made when the screen or the network API first needs it. */
    private static final class Lens {
        static final CardVendor<ZoomIo> VENDOR;

        static {
            Mt9681Zoom zoom = new Mt9681Zoom(new ZoomGmpf(), R.string.game_fast_zoom, line -> Log.i(Unit.TAG, "zoom: " + line));
            zoom.timer(Mt9681Card.motor(zoom.motor(), "lens shift", zoom::timeUp)::arm);
            VENDOR = new Mt9681Card<>(zoom);
        }
    }

    private static class Kind implements ZoomKind {
        @Override public ShiftIo.Kind shift() { return ShiftIo.Kind.LENS; }

        @Override public Gear gear() { return Gear.RESETS; }

        @Override public int shiftTitle() { return R.string.lumen_m_lens_shift; }

        @Override public int shiftLine(boolean fine) { return fine ? R.string.lumen_fine_steps_gear_key_normal : R.string.lumen_gear_key_fine_steps; }

        @Override public int text(ShiftIo.Says says) {
            return says == ShiftIo.Says.UNKNOWN ? R.string.lens_unknown : says == ShiftIo.Says.RESET && sizes() ? R.string.zs_reset_done : 0;
        }
    }

    private static final ZoomKind BOTH = new Kind(), SHIFT = new Kind() {
        @Override public boolean sizes() { return false; }

        @Override public int title() { return shiftTitle(); }
    };

    @Override public Set<FeatureId> screens() { return EnumSet.of(FeatureId.ZOOM, FeatureId.ZOOM_SHIFT); }

    @Override public boolean open(Context app, FeatureId screen, Runnable back) {
        boolean alone = screen == FeatureId.ZOOM_SHIFT;
        if (ModelMenu.lacks(Unit.model(), FeatureId.ZOOM) || alone && !ModelMenu.of(Unit.model()).has(FeatureId.ZOOM_SHIFT)
                || !EyeCover.allows(app, alone ? "lens shift" : "zoom and shift")) return false;
        return ZoomPanel.open(app, MenuHost.host(app), Lens.VENDOR, alone ? SHIFT : BOTH, back);
    }

    @Override public List<OwedCalls.Close> owed() { return Mt9681Zoom.owed(new ZoomGmpf()); }

    @Override public ProjectorFeatures.Result lensStep(String motor, String dir, int steps, BooleanSupplier may) {
        ZoomSteps lens = new ZoomSteps(Lens.VENDOR, may, LensPulse.THREAD, line -> Log.i(Unit.TAG, "lens steps: " + line));
        ProjectorFeatures.Result r = lens.run(motor, dir, steps);
        return lens.rule() == 0 ? r : ProjectorFeatures.Result.refused("game_fast_zoom", null);
    }
}
