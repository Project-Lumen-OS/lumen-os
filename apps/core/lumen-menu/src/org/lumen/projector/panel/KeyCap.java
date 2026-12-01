// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;

import org.lumen.projector.R;
import org.lumen.projector.ui.Theme;

/**
 * A remote key drawn as a round cap for a key guide, in the look of the stock zoom screen's guide icons (newsettings
 * ic_zoom_move_ok / _left_right / _keyboard / _menu: a 40 px disc in a 48 px box, the key's mark cut out of it). Our
 * own drawing: the arrows are triangles, OK is the word, MENU is the gear of the remote (lumen_ic_settings), and the
 * held OK (no stock icon) is the OK cap inside an open ring, the usual mark of a long press. One colour, no asset.
 */
public final class KeyCap extends Drawable {
    /** The keys a cap shows. */
    public static final int OK = 0, HOLD_OK = 1, LEFT_RIGHT = 2, ARROWS = 3, MENU = 4;
    private static final String[] NAMES = {"OK", "HOLD_OK", "LEFT_RIGHT", "ARROWS", "MENU"};
    /** Design px: the box, the disc, the held OK's smaller disc and its ring, the mark sizes. */
    static final float BOX = 48f, DISC = 40f, HOLD_DISC = 30f, HOLD_RING = 43f, HOLD_RING_W = 3f, HOLD_SWEEP = 270f;
    static final float OK_TEXT = 19f, HOLD_OK_TEXT = 14f, GEAR = 26f;

    private final Context ctx;
    private final int key;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), cut = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF oval = new RectF();
    private final int base;
    private int colour;

    public KeyCap(Context c, int key, int colour) {
        this.ctx = c;
        this.key = key;
        this.base = colour;
        this.colour = colour;
        cut.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
        cut.setColor(org.lumen.ui.theme.Theme.Color.BLACK);
        cut.setTextAlign(Paint.Align.CENTER);
        cut.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD)); // theme: the key's mark, a glyph, not text
    }

    public int key() { return key; }

    /** The key's name for logs (OK, HOLD_OK, LEFT_RIGHT, ARROWS, MENU). */
    public static String name(int key) { return key >= 0 && key < NAMES.length ? NAMES[key] : "?"; }

    @Override public int getIntrinsicWidth() { return Theme.px(ctx, BOX); }

    @Override public int getIntrinsicHeight() { return Theme.px(ctx, BOX); }

    @Override
    public void draw(Canvas c) {
        Rect b = getBounds();
        float s = Math.min(b.width(), b.height()) / BOX, cx = b.exactCenterX(), cy = b.exactCenterY();
        int layer = c.saveLayer(b.left, b.top, b.right, b.bottom, null);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(colour);
        c.drawCircle(cx, cy, (key == HOLD_OK ? HOLD_DISC : DISC) / 2f * s, fill);
        switch (key) {
            case OK: word(c, cx, cy, OK_TEXT * s); break;
            case HOLD_OK: word(c, cx, cy, HOLD_OK_TEXT * s); break;
            case LEFT_RIGHT: triangle(c, cx, cy, s, -1, 0); triangle(c, cx, cy, s, 1, 0); break;
            case ARROWS:
                triangle(c, cx, cy, s, -1, 0); triangle(c, cx, cy, s, 1, 0);
                triangle(c, cx, cy, s, 0, -1); triangle(c, cx, cy, s, 0, 1);
                break;
            default: gear(c, cx, cy, GEAR * s); break;
        }
        c.restoreToCount(layer);
        if (key == HOLD_OK) {                       // the long-press ring, open at the top left
            float r = HOLD_RING / 2f * s;
            oval.set(cx - r, cy - r, cx + r, cy + r);
            fill.setStyle(Paint.Style.STROKE);
            fill.setStrokeWidth(HOLD_RING_W * s);
            fill.setStrokeCap(Paint.Cap.ROUND);
            c.drawArc(oval, -90f, HOLD_SWEEP, false, fill);
        }
    }

    /** The word OK cut out of the disc. */
    private void word(Canvas c, float cx, float cy, float size) {
        cut.setTextSize(size);
        c.drawText("OK", cx, cy - (cut.descent() + cut.ascent()) / 2f, cut);
    }

    /** One arrow (a triangle) cut out of the disc, pointing to (dx, dy), its tip 12 px from the centre. */
    private void triangle(Canvas c, float cx, float cy, float s, int dx, int dy) {
        float tip = 12f * s, base = 6.5f * s, half = 6f * s;
        path.reset();
        if (dx != 0) {
            path.moveTo(cx + dx * tip, cy);
            path.lineTo(cx + dx * base, cy - half);
            path.lineTo(cx + dx * base, cy + half);
        } else {
            path.moveTo(cx, cy + dy * tip);
            path.lineTo(cx - half, cy + dy * base);
            path.lineTo(cx + half, cy + dy * base);
        }
        path.close();
        c.drawPath(path, cut);
    }

    /** The remote's gear (Material Symbols settings) cut out of the disc. */
    private void gear(Canvas c, float cx, float cy, float size) {
        Drawable d = ctx.getDrawable(R.drawable.lumen_ic_settings);
        if (d == null) return;
        d = d.mutate();
        d.setTint(org.lumen.ui.theme.Theme.Color.BLACK);
        int h = Math.round(size / 2f);
        d.setBounds(Math.round(cx) - h, Math.round(cy) - h, Math.round(cx) + h, Math.round(cy) + h);
        int l = c.saveLayer(cx - h, cy - h, cx + h, cy + h, cut);
        d.draw(c);
        c.restoreToCount(l);
    }

    @Override
    public void setAlpha(int alpha) {
        int a = Math.round(((base >>> 24) & 0xFF) * Math.max(0, Math.min(255, alpha)) / 255f);
        colour = (base & 0x00FFFFFF) | (a << 24);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter cf) { fill.setColorFilter(cf); }

    @Override
    public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
