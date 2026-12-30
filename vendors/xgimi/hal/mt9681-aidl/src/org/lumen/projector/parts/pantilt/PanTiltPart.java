// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.pantilt;

import android.content.Context;
import android.util.Log;

import org.lumen.menu.FeatureId;
import org.lumen.projector.Mt9681Part;
import org.lumen.projector.R;
import org.lumen.projector.eye.EyeCover;
import org.lumen.projector.geometry.CardVendor;
import org.lumen.projector.geometry.Mt9681Card;
import org.lumen.projector.geometry.OwedCalls;
import org.lumen.projector.geometry.ShiftIo;
import org.lumen.projector.geometry.ZoomIo;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.model.Unit;
import org.lumen.projector.panel.MenuHost;
import org.lumen.projector.panel.ZoomKind;
import org.lumen.projector.panel.ZoomPanel;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * The screen shift: the zoom screen without a size. On a pan-tilt head with motors the projector turns past the edge of the panel, the gear stops
 * the head, and no menu opens over a projector that may turn. No model of this family has one: their stands are moved by hand.
 */
public final class PanTiltPart implements Mt9681Part {
    private static boolean head() { return ModelMenu.of(Unit.model()).panTilt(); }

    /** Made when the screen first opens. */
    private static final class Mover {
        static final CardVendor<ZoomIo> VENDOR;

        static {
            PanTiltGmpf g = new PanTiltGmpf();
            PanTiltShift move = new PanTiltShift(g, g, head() ? PanTiltMove.Head.PANS : PanTiltMove.Head.NONE, R.string.game_fast_zoom,
                    line -> Log.i(Unit.TAG, "screen shift: " + line));
            move.timer(Mt9681Card.motor(move.motor(), "pan-tilt head", move.motor()::timeUp)::arm);
            VENDOR = new Mt9681Card<>(move);
        }
    }

    private static final ZoomKind KIND = new ZoomKind() {
        @Override public boolean sizes() { return false; }

        @Override public ShiftIo.Kind shift() { return head() ? ShiftIo.Kind.HEAD : ShiftIo.Kind.DIGITAL; }

        @Override public Gear gear() { return Gear.STOPS; }

        @Override public int title() { return R.string.lumen_m_zoom_move; }

        @Override public int shiftTitle() { return R.string.lumen_m_zoom_move; }

        @Override public int shiftLine(boolean fine) { return head() ? R.string.lumen_m_move_hint : 0; }

        @Override public int text(ShiftIo.Says says) { return says == ShiftIo.Says.TURNS ? R.string.move_head : 0; }
    };

    @Override public Set<FeatureId> screens() { return EnumSet.of(FeatureId.ZOOM_MOVE); }

    @Override public boolean open(Context app, FeatureId screen, Runnable back) {
        if (!ModelMenu.of(Unit.model()).has(FeatureId.ZOOM_MOVE) || !EyeCover.allows(app, "screen shift")) return false;
        return ZoomPanel.open(app, MenuHost.host(app), Mover.VENDOR, KIND, back);
    }

    @Override public List<OwedCalls.Close> owed() { return head() ? PanTiltMove.owed(new PanTiltGmpf()) : List.of(); }
}
