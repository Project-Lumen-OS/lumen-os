// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewOutlineProvider;

import org.lumen.ui.theme.Ui;

/**
 * A module's art (catalog format 3, the module's own scheme of how it works): the checked picture at the width it is
 * given, its height by the picture's aspect (at most StoreStyle.ART_MAX_H) or squeezed into the room the panel leaves
 * (ArtFit), clipped to the menu card's radius. A squeezed picture sits centred on its own ground colour (its corner
 * pixel), so the box keeps the panel's width. The picture carries its own dark ground, so it reads the same in light
 * and dark palettes. Decorative: the text above says what it shows, so it is no stop for the screen reader.
 */
final class ArtView extends View {
    private final Bitmap art;
    private final int ground;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Rect src;
    private final Rect dst = new Rect();

    ArtView(Context c, Bitmap art) {
        super(c);
        this.art = art;
        this.ground = art.getPixel(0, 0);
        this.src = new Rect(0, 0, art.getWidth(), art.getHeight());
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        float r = Ui.pxf(c, StoreStyle.ART_RADIUS);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), r);
            }
        });
        setClipToOutline(true);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int w = MeasureSpec.getSize(widthSpec);
        int room = MeasureSpec.getMode(heightSpec) == MeasureSpec.UNSPECIFIED ? -1 : MeasureSpec.getSize(heightSpec);
        setMeasuredDimension(w, ArtFit.height(w, art.getWidth(), art.getHeight(), Ui.px(getContext(), StoreStyle.ART_MAX_H), room));
    }

    @Override
    protected void onDraw(Canvas cv) {
        // the whole picture, centred at its aspect on its own ground (a squeezed one keeps the box's width)
        cv.drawColor(ground);
        float s = Math.min(getWidth() / (float) art.getWidth(), getHeight() / (float) art.getHeight());
        int w = Math.round(art.getWidth() * s), h = Math.round(art.getHeight() * s);
        int x = (getWidth() - w) / 2, y = (getHeight() - h) / 2;
        dst.set(x, y, x + w, y + h);
        cv.drawBitmap(art, src, dst, paint);
    }
}
