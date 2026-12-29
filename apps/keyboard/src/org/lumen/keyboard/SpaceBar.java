// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.keyboard;

import android.graphics.Canvas;
import android.graphics.Paint;

/** The space bar while several languages are on: the sign of a space, as wide as the key, and the name of the language in it. */
public final class SpaceBar {
    /** Parts of the height of the key: the line, its distance from the lower edge, how far its ends reach up, how far the name moves up for it. */
    private static final float LINE = 0.055f, BELOW = 0.05f, ENDS = 0.32f, NAME_UP = 0.1f;

    private SpaceBar() {}

    /** {@code paint} has the colour, the font and the size of the name, and writes from its middle. */
    public static void draw(Canvas canvas, int width, int height, String name, Paint paint) {
        float line = Math.max(1f, height * LINE), bottom = height * (1 - BELOW), top = bottom - height * ENDS;
        canvas.drawRect(0, bottom - line, width, bottom, paint);
        canvas.drawRect(0, top, line, bottom, paint);
        canvas.drawRect(width - line, top, width, bottom, paint);
        canvas.drawText(name, width / 2f, height * (0.5f - NAME_UP) + (paint.getTextSize() - paint.descent()) / 2, paint);
    }
}
