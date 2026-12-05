// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package android.graphics;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.font.FontRenderContext;

/** Host stub of Paint: colour, fill or stroke, stroke width, text size and face, text width. */
public class Paint {
    public static final int ANTI_ALIAS_FLAG = 1;

    public enum Style { FILL, STROKE }

    private static final FontRenderContext FRC = new FontRenderContext(null, true, true);
    int color = 0xFF000000;
    Style style = Style.FILL;
    float strokeWidth = 1, textSize = 12;
    Typeface typeface = Typeface.DEFAULT;
    Shader shader;

    public Paint() {}

    public Paint(int flags) {}

    public void setColor(int c) { color = c; }

    public void setStyle(Style s) { style = s; }

    public Shader setShader(Shader s) { shader = s; return s; }

    public void setStrokeWidth(float w) { strokeWidth = w; }

    public void setTextSize(float s) { textSize = s; }

    public Typeface setTypeface(Typeface t) { typeface = t; return t; }

    public float measureText(String t) {
        return (float) Typeface.font(typeface, textSize).getStringBounds(t, FRC).getWidth();
    }

    Color awt() { return new Color(color, true); }

    BasicStroke stroke() { return new BasicStroke(strokeWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND); }
}
