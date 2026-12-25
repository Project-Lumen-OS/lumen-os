// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.corners;

import android.util.Log;

import org.lumen.menu.KeystoneStep;
import org.lumen.projector.R;
import org.lumen.projector.geometry.Corners;
import org.lumen.projector.geometry.CornersIo;
import org.lumen.projector.geometry.GeometryHal;
import org.lumen.projector.geometry.GeometrySession;
import org.lumen.projector.geometry.Keystone;
import org.lumen.projector.hal.Hal;
import org.lumen.projector.hal.Sequences;
import org.lumen.projector.model.RealCinema;
import org.lumen.projector.model.Unit;

/**
 * The four corners of the MT9681 projectors, as the stock newsettings KeyStoneWind in its four point mode: the game rule, the
 * window session ({@link GeometrySession}: 147(1) and the move auto keystone paused, 185(true, 0) with the first key that is not
 * BACK, and back), 16 the corners, 64 the check, 15 the new corners, and 16 again before the next step. As on the stock, a corner
 * moves from wherever it is if its new place passes the check. The reset is the stock's MENU: the corners alone
 * ({@link Sequences#cornerReset}). The step is the one of the unit's feature.xml (user_manu_keystone_step_x and _y; the MIRA 4K has y
 * 3.0). Not sent, as from no page of Lumen here: generateLogoByTrapezoid (56), the vendor draws its boot logo by itself.
 */
public final class Mt9681Corners implements CornersIo {
    /** The panel in the pixels of the corners. The whole picture ends at the last ones (stock GmTrapzoidUtils.checkKeystoneCorrection). */
    private static final int WIDTH = 3840, HEIGHT = 2160;

    /** The four corners with the other 77 points of the vendor's grid, which go back as they came. */
    private static final class OnGrid extends Corners {
        private final Keystone.Grid from;

        OnGrid(Keystone.Grid from) {
            super(WIDTH, HEIGHT, WIDTH - 1, HEIGHT - 1);
            this.from = from;
        }

        static OnGrid read(Keystone.Grid g) {
            Keystone.requireFourPoint(g);
            OnGrid c = new OnGrid(g);
            for (int i = 0; i < 4; i++) c.set(i, g.x[Keystone.CORNER[i]], g.y[Keystone.CORNER[i]]);
            return c;
        }

        public Keystone.Grid grid() {
            Keystone.Grid g = from.copy();
            for (int i = 0; i < 4; i++) {
                g.x[Keystone.CORNER[i]] = x(i);
                g.y[Keystone.CORNER[i]] = y(i);
            }
            return g;
        }

        @Override protected Corners blank() { return new OnGrid(from); }
    }

    private final Hal h;
    private final GeometryHal window;
    private final GeometrySession session;

    public Mt9681Corners(Hal h, GeometryHal window) {
        this.h = h;
        this.window = window;
        this.session = new GeometrySession(window, GeometrySession.Kind.KEYSTONE);
    }

    @Override public int refusal() throws Exception { return GeometrySession.gameFast(window) ? R.string.game_fast_keystone : 0; }

    /** Each call stands alone, as on the stock: one that got lost does not keep the page shut. */
    @Override public boolean open(String who) {
        try {
            session.open();
        } catch (Exception e) {
            Log.w(Unit.TAG, who + " open: " + e);
        }
        return true;
    }

    @Override public Corners read() throws Exception { return OnGrid.read(h.keystoneGet()); }

    @Override public boolean check(Corners c) throws Exception { return h.keystoneCheck(((OnGrid) c).grid()); }

    @Override public int apply(Corners c) throws Exception { return h.keystoneApply(((OnGrid) c).grid()) ? 1 : 0; }

    @Override public String reset() throws Exception { return "38(0)" + (Sequences.cornerReset(h) ? ", 85(0, 0)" : ""); }

    @Override public KeystoneStep step() { return KeystoneStep.of(RealCinema.featureXml(Unit.model())); }

    @Override public boolean startsAnywhere() { return true; }

    @Override public boolean readsBack() { return true; }

    @Override public void firstKey() throws Exception { session.key(); }

    @Override public boolean close(String who, boolean moved) {
        try {
            session.close();
            return true;
        } catch (Exception e) {
            Log.w(Unit.TAG, who + " close: " + e);
            return false;
        }
    }

    /** A grid of another mode, or a corner off the panel. */
    @Override public boolean badReply(Throwable t) { return t instanceof IllegalArgumentException || t instanceof IllegalStateException; }
}
