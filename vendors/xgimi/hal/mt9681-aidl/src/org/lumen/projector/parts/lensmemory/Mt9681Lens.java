// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.lensmemory;

import org.lumen.projector.geometry.GeometryOwed;
import org.lumen.projector.geometry.Keystone;
import org.lumen.projector.geometry.LensSnapshot;
import org.lumen.projector.parts.zoom.ZoomHal;
import org.lumen.projector.picture.PictureHal;

import java.util.Arrays;

/** The lens of an MT9681 projector for Lumen's own copies of its stored positions: the reads and moves of the stock's pages for the zoom, the shift, the light and the corners. */
final class Mt9681Lens implements LensSnapshot.Lens {
    /** A corner counts as put back within this many pixels: half of the stock keystone step to the side. */
    private static final int CORNER_NEAR = 3;

    private final ZoomHal h;
    private final PictureHal page;

    Mt9681Lens(ZoomHal h, PictureHal page) {
        this.h = h;
        this.page = page;
    }

    @Override public void zoomStart() throws Exception {
        GeometryOwed.mustOwe(GeometryOwed.ZOOM);
        h.zoomStart();
    }

    @Override public void zoomFinish() throws Exception {
        h.zoomFinish();
        GeometryOwed.paid(GeometryOwed.ZOOM);
    }

    @Override public int[] zoomStep() throws Exception { return h.zoomStep(); }

    @Override public int[] zoomLimitStep() throws Exception { return h.zoomLimitStep(); }

    @Override public int zoomOptical(int step) throws Exception { return h.zoomOptical(step); }

    @Override public int zoomDigital(int step) throws Exception { return h.zoomDigital(step); }

    @Override public int zoomLimit(int zone) throws Exception { return h.zoomLimit(zone); }

    @Override public String shiftHalls() throws Exception { return h.shiftHalls(); }

    @Override public int[] shiftShares() throws Exception { return LensSnapshot.shares(h.shiftPosition(0), h.shiftPosition(1)); }

    @Override public boolean shiftAim(LensSnapshot.Axis axis, int hall) throws Exception {
        return h.shiftAim(axis == LensSnapshot.Axis.H ? ZoomHal.SHIFT_AIM_H : ZoomHal.SHIFT_AIM_V, hall);
    }

    @Override public int irisLevel() throws Exception { return page.irisLevel(); }

    @Override public void irisLevelSet(int level) throws Exception { page.irisLevelSet(level); }

    @Override public int lightLevel() throws Exception { return page.lightLevel(); }

    @Override public boolean lightTakes(int level) { return level >= PictureHal.LIGHT_MIN && level <= PictureHal.LIGHT_MAX; }

    @Override public void lightLevelSet(int level) throws Exception { page.lightLevelSet(level); }

    /** The keystone grid's four corners (Keystone.CORNER order), in the four-point mode only. */
    @Override public int[] corners() throws Exception { return Keystone.corners(h.keystoneGet()); }

    /**
     * The corners into the grid the unit has now, checked as the corner page checks; none sent if they stand. The answer of 15 says nothing:
     * the vendor's 0 for "done" arrives as false (its own recall takes 0 as done, the corner page does not look at it), so the grid is read again.
     */
    @Override public boolean cornersBack(int[] c) throws Exception {
        Keystone.Grid g = h.keystoneGet();
        if (g == null || g.mode != Keystone.MODE_FOUR_POINT) return false;
        if (Arrays.equals(c, Keystone.corners(g))) return true;
        Keystone.Grid n = g.copy();
        for (int i = 0; i < 4; i++) {
            n.x[Keystone.CORNER[i]] = c[2 * i];
            n.y[Keystone.CORNER[i]] = c[2 * i + 1];
        }
        if (!h.keystoneCheck(n)) return false;
        h.keystoneApply(n);
        return stand(c, Keystone.corners(h.keystoneGet()));
    }

    /** The corners read back after a write are the ones asked for, give or take the vendor's rounding. */
    private static boolean stand(int[] want, int[] now) {
        if (now == null) return false;
        for (int i = 0; i < want.length; i++) if (Math.abs(want[i] - now[i]) > CORNER_NEAR) return false;
        return true;
    }
}
