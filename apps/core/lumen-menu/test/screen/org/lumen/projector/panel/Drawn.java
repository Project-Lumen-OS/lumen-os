// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.View;

/** A view of the menu as it is drawn, for a test with real pixels (GraphicsMode NATIVE). */
final class Drawn {
    final Bitmap bitmap;

    private Drawn(Bitmap bitmap) { this.bitmap = bitmap; }

    /** {@code v} laid out as wide as {@code w} and as tall as {@code h}, or as it wants with 0, over {@code background}. */
    static Drawn of(View v, int w, int h, int background) {
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                h == 0 ? View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED) : View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        v.layout(0, 0, w, h == 0 ? v.getMeasuredHeight() : h);
        return onScreen(v, background);
    }

    /** {@code v} with the size that it has. */
    static Drawn onScreen(View v, int background) {
        Bitmap b = Bitmap.createBitmap(Math.max(1, v.getWidth()), Math.max(1, v.getHeight()), Bitmap.Config.ARGB_8888);
        b.eraseColor(background);
        v.draw(new Canvas(b));
        return new Drawn(b);
    }

    int height() { return bitmap.getHeight(); }

    int at(double x, double y) { return bitmap.getPixel((int) Math.round(x), (int) Math.round(y)); }

    String hex(double x, double y) { return String.format("#%08X", at(x, y)); }

    /** The blue of the focus. */
    boolean accent(double x, double y) {
        int c = at(x, y);
        return Color.blue(c) > 150 && Color.blue(c) > Color.red(c) + 60 && Color.blue(c) > Color.green(c) + 30;
    }

    boolean bright(double x, double y) {
        int c = at(x, y);
        return Color.red(c) > 150 && Color.green(c) > 150 && Color.blue(c) > 150;
    }

    int light(double x, double y) {
        int c = at(x, y);
        return (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000;
    }

    /** How many of its pixels, every third one of each third line, are others than in {@code o}. */
    int differs(Drawn o) {
        int n = 0;
        for (int y = 0; y < Math.min(height(), o.height()); y += 3)
            for (int x = 0; x < Math.min(bitmap.getWidth(), o.bitmap.getWidth()); x += 3) if (at(x, y) != o.at(x, y)) n++;
        return n;
    }
}
