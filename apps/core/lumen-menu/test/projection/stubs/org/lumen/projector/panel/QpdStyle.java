// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.text.TextPaint;

import org.lumen.ui.theme.TextStyle;
import org.lumen.ui.theme.Ui;

import java.awt.Font;
import java.io.File;

/** Host stub of QpdStyle: the colours QpdTip uses and its text paint, Inter from -Dfont.inter when given. */
final class QpdStyle {
    static final int INK = 0xFFF4F4F6;
    static final int MUTE = 0x8FF4F4F6;
    static final int PANEL = 0xF016171A;
    static final int ACCENT = 0xFF3B78E7;

    private QpdStyle() {}

    private static Font base;

    static synchronized Font font() {
        if (base != null) return base;
        String path = System.getProperty("font.inter");
        try {
            base = path == null ? null : Font.createFont(Font.TRUETYPE_FONT, new File(path));
        } catch (Exception e) {
            base = null;
        }
        if (base == null) base = new Font(Font.SANS_SERIF, Font.PLAIN, 12);
        return base;
    }

    /** The real QpdStyle.text: a paint in a text role (lumen-ui TextStyle) and colour. */
    static TextPaint text(Context c, TextStyle s, int color) {
        TextPaint p = new TextPaint(0);
        p.setTextSize(Ui.pxf(c, s.size));
        p.setColor(color);
        p.setAwtFont(font().deriveFont(s.weight >= 600 ? Font.BOLD : Font.PLAIN));
        return p;
    }
}
