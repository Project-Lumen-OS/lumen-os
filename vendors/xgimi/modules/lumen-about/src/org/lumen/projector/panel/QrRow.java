// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.view.Gravity;
import android.widget.FrameLayout;

import org.lumen.projector.ui.PanelTheme;
import org.lumen.qr.QrView;

/** A QR code as a row of a menu page ({@link XgimiSystemPage}): the code on the row's start side, a phone opens it. */
final class QrRow extends FrameLayout {
    /** The code's side, design px. */
    static final int SIDE = 330;
    private final QrView code;

    QrRow(Context c) {
        super(c);
        code = new QrView(c, "").corner(org.lumen.ui.theme.Ui.pxf(c, org.lumen.ui.theme.Theme.Radius.CARD));
        int side = PanelTheme.px(c, SIDE), pad = PanelTheme.px(c, 12);
        setPadding(pad, pad, pad, pad);
        addView(code, new LayoutParams(side, side, Gravity.START | Gravity.CENTER_VERTICAL));
    }

    void setText(String text) {
        code.setText(text);
        setContentDescription(text);
    }
}
