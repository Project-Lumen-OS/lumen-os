// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.HwBlob;

import org.lumen.projector.geometry.Corners;

/**
 * The four corners of the keystone of the Play 6 ({@link KstBlob}), in the pixels of its panel of 1920 x 1080 (G58/panel/xgimi_1080p_lvds.ini m_wPanelWidth and
 * m_wPanelHeight; the stock logo prop reads 0,1 .. 1919,1080). Nobody has seen on a unit that 186 reports this space. The edge itself counts as a place here,
 * because nobody knows the vendor's own whole picture: after a reset it is what the vendor reports.
 */
public final class Play6KstPoint extends Corners {
    private static final int PANEL_W = 1920, PANEL_H = 1080;

    /** What 186 answered for this set, null for one made here. */
    private String raw;

    public Play6KstPoint() { super(PANEL_W, PANEL_H, PANEL_W, PANEL_H); }

    @Override public Play6KstPoint set(int corner, int px, int py) {
        super.set(corner, px, py);
        return this;
    }

    @Override public Play6KstPoint copy() { return (Play6KstPoint) super.copy(); }

    @Override protected Corners blank() { return new Play6KstPoint(); }

    /** For 150 and 185. */
    HwBlob toBlob() { return KstBlob.of(this); }

    /** The answer of 186. A corner outside of the panel throws. */
    static Play6KstPoint fromBlob(HwBlob b) {
        Play6KstPoint p = new Play6KstPoint();
        p.raw = KstBlob.read(b, p);
        return p;
    }

    @Override public String raw() { return raw != null ? raw : "-"; }
}
