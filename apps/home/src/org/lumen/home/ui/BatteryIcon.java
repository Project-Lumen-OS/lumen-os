// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.ui;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/** A battery as full as it is, with a bolt while the power adapter is in: cut out of the fill and solid over the empty part, so it reads at every level. */
final class BatteryIcon extends Drawable {
    /** In a box of 30, as the icons beside it. */
    private static final float BOX = 30, W = 25, H = 14, LINE = 2, ROUND = 4, FREE = 1.5f, CAP_W = 2.5f, CAP_H = 6, BOLT_W = 8, BOLT_H = 13;
    /** The bolt in a box of 1 (x, y pairs): the top, the left, the inner corner, the tip, the right, the inner corner. */
    private static final float[] BOLT = {0.70f, 0f, 0.05f, 0.58f, 0.47f, 0.58f, 0.30f, 1f, 0.95f, 0.42f, 0.53f, 0.42f};

    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mR = new RectF();
    private final Path mFill = new Path(), mBolt = new Path();

    BatteryIcon(int level, boolean adapter) {
        float in = LINE + FREE, top = (BOX - H) / 2;
        if (level > 0) mFill.addRect(in, top + in, in + Math.max(1, (W - 2 * in) * level / 100f), top + H - in, Path.Direction.CW);
        if (!adapter) return;
        float x = (W - BOLT_W) / 2, y = (BOX - BOLT_H) / 2;
        for (int i = 0; i < BOLT.length; i += 2) {
            if (i == 0) mBolt.moveTo(x + BOLT[0] * BOLT_W, y + BOLT[1] * BOLT_H);
            else mBolt.lineTo(x + BOLT[i] * BOLT_W, y + BOLT[i + 1] * BOLT_H);
        }
        mBolt.close();
        Path full = new Path(mFill);
        mFill.op(mBolt, Path.Op.DIFFERENCE);
        mBolt.op(full, Path.Op.DIFFERENCE);
    }

    @Override
    public void draw(Canvas c) {
        c.save();
        c.translate(getBounds().left, getBounds().top);
        c.scale(getBounds().width() / BOX, getBounds().height() / BOX);
        float top = (BOX - H) / 2;
        mPaint.setColor(Theme.WHITE);                         // the view tints it
        mPaint.setStyle(Paint.Style.STROKE);
        mPaint.setStrokeWidth(LINE);
        mR.set(LINE / 2, top + LINE / 2, W - LINE / 2, top + H - LINE / 2);
        c.drawRoundRect(mR, ROUND, ROUND, mPaint);
        mPaint.setStyle(Paint.Style.FILL);
        mR.set(W + 1, (BOX - CAP_H) / 2, W + 1 + CAP_W, (BOX + CAP_H) / 2);
        c.drawRoundRect(mR, 1, 1, mPaint);
        c.drawPath(mFill, mPaint);
        c.drawPath(mBolt, mPaint);
        c.restore();
    }

    @Override public void setAlpha(int alpha) { }

    @Override public void setColorFilter(ColorFilter f) {
        mPaint.setColorFilter(f);
        invalidateSelf();
    }

    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
