// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.graphics;

import java.awt.Font;
import java.io.File;

/** Host stub: Inter (lumen-menu assets, system property font.inter) stands in for the device's sans-serif. */
public final class Typeface {
    public static final Typeface DEFAULT = new Typeface(false), DEFAULT_BOLD = new Typeface(true);
    private static Font base;
    final boolean bold;

    private Typeface(boolean bold) { this.bold = bold; }

    static Font font(Typeface t, float size) {
        if (base == null) {
            try {
                base = Font.createFont(Font.TRUETYPE_FONT, new File(System.getProperty("font.inter")));
            } catch (Exception e) {
                base = new Font(Font.SANS_SERIF, Font.PLAIN, 12);
            }
        }
        boolean bold = t != null && t.bold;
        return base.deriveFont(bold ? Font.BOLD : Font.PLAIN, size);
    }
}
