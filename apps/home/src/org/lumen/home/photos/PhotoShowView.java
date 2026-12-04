// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.photos;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.View;

/**
 * The slideshow of the Photos screensaver: each photo covers the screen and drifts slowly ({@link KenBurns}) for its
 * whole time on screen, the next one comes in with one plain cross fade over it (the theme's PHOTO_FADE, ease in and
 * out). Draws while running only. Main thread.
 */
final class PhotoShowView extends View {
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final Matrix m = new Matrix();
    private Bitmap cur, next;
    private int curSlot, nextSlot;
    private long curStart, nextStart;
    private boolean running;

    PhotoShowView(Context c) {
        super(c);
    }

    /** The next photo (photo number {@code slot} of this start): the first one shows at once, later ones fade in. */
    void show(Bitmap b, int slot) {
        long now = SystemClock.uptimeMillis();
        if (cur == null) {
            cur = b;
            curSlot = slot;
            curStart = now - KenBurns.FADE_MS;      // the first photo is simply there
        } else {
            if (next != null) promote();
            next = b;
            nextSlot = slot;
            nextStart = now;
        }
        invalidate();
    }

    boolean hasPhoto() {
        return cur != null;
    }

    void setRunning(boolean on) {
        running = on;
        if (on) invalidate();
    }

    private void promote() {
        cur = next;
        curSlot = nextSlot;
        curStart = nextStart;
        next = null;
    }

    @Override
    protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        if (next != null && now - nextStart >= KenBurns.FADE_MS) promote();
        if (cur != null) draw(c, cur, curSlot, now - curStart, 1f);
        if (next != null) draw(c, next, nextSlot, now - nextStart, KenBurns.fade(now - nextStart, KenBurns.FADE_MS));
        if (running && cur != null) postInvalidateOnAnimation();
    }

    private void draw(Canvas c, Bitmap b, int slot, long ms, float alpha) {
        float t = ms / (float) (KenBurns.SLOT_MS + KenBurns.FADE_MS);
        float[] k = KenBurns.at(b.getWidth(), b.getHeight(), getWidth(), getHeight(), slot, t, KenBurns.ZOOM);
        m.setScale(k[0], k[0]);
        m.postTranslate(k[1], k[2]);
        paint.setAlpha(Math.round(alpha * 255));
        c.drawBitmap(b, m, paint);
    }
}
