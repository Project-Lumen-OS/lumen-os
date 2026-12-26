// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.HwBlob;

import org.lumen.projector.geometry.Corners;

/**
 * The four corners of the keystone of the Z9X and the RS 20 ({@link KstBlob}), in the pixels of the DLP panel of 3840 x 2160: 186 answers (200,300) (3594,14)
 * (3798,1968) (86,2108) for a moved picture, the panel files of the G0082 say m_wPanelWidth 3840 and m_wPanelHeight 2160, and the vendor's own full frame is
 * 0,0 .. 3839,2159 (libxgimi, persist.sys.keystone.positions). A read may report the edge itself, a key moves a corner to the last pixel. CornerView maps the
 * panel to the screen.
 */
public final class KstPoint extends Corners {
    public static final int PANEL_W = 3840, PANEL_H = 2160;
    /** The last pixel: the vendor's full frame. */
    public static final int MAX_X = PANEL_W - 1, MAX_Y = PANEL_H - 1;

    /** What 186 answered for this set, null for one made here. */
    private String raw;

    public KstPoint() { super(PANEL_W, PANEL_H, MAX_X, MAX_Y); }

    /** No keystone: the vendor's full frame. */
    public static KstPoint fullFrame() {
        KstPoint p = new KstPoint();
        p.set(TL, 0, 0);
        p.set(TR, MAX_X, 0);
        p.set(BR, MAX_X, MAX_Y);
        p.set(BL, 0, MAX_Y);
        return p;
    }

    @Override public KstPoint copy() { return (KstPoint) super.copy(); }

    @Override protected Corners blank() { return new KstPoint(); }

    /** For 150 and 185. */
    HwBlob toBlob() { return KstBlob.of(this); }

    /** The answer of 186. A corner outside of the panel throws. */
    static KstPoint fromBlob(HwBlob b) {
        KstPoint p = new KstPoint();
        p.raw = KstBlob.read(b, p);
        return p;
    }

    @Override public String raw() { return raw != null ? raw : "-"; }
}
