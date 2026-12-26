// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.sky;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

import org.lumen.ui.theme.Theme;

/**
 * Draws one rendered minute of the sky ({@link SkyRenderer.Frame}): its bitmaps, the sun, what moves ({@link SkyMotion}) as vectors at the
 * real resolution, and the scrim that a clock is read on. In design px of the 1920x1080 frame, which covers the view, centred. Nothing is
 * allocated while it draws.
 */
final class SkyPainter {
    static final int BG = Theme.Color.NIGHT_BG;
    /** The bottom scrim: its height at full strength in design px, and the solid part of it. */
    static final float SCRIM_H = 620f, SCRIM_SOLID = 0.44f;

    private final SkyMotion mMotion = new SkyMotion();
    private float mS = 1, mOx, mOy;
    private float mScrim, mScrimTop = 1080;

    private final Paint mBmp = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint mDot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mScrimPaint = new Paint(Paint.DITHER_FLAG);
    private final RectF mDst = new RectF();
    private final Path mBird = new Path();
    private final float[] mRain = new float[SkyMotion.DROPS * 4];
    private Bitmap mGlow;

    SkyPainter() {
        mStroke.setStyle(Paint.Style.STROKE);
        mStroke.setStrokeCap(Paint.Cap.ROUND);
        mStroke.setStrokeJoin(Paint.Join.ROUND);
    }

    /** The size of the view: real px per design px is its answer. */
    float resize(int w, int h) {
        // "slice": cover the view with the 1920x1080 design frame, centred
        mS = Math.max(w / 1920f, h / 1080f);
        mOx = (w - 1920 * mS) / 2;
        mOy = (h - 1080 * mS) / 2;
        return mS;
    }

    /** False when nothing changes. */
    boolean scrim(float strength) {
        float b = SkyLook.clamp01(strength);
        if (b == mScrim) return false;
        mScrim = b;
        mScrimTop = 1080 - SCRIM_H * b;
        mScrimPaint.setShader(b <= 0 ? null : new LinearGradient(0, 1080, 0, mScrimTop,
                new int[]{SkyLook.alpha(BG, b), SkyLook.alpha(BG, b), SkyLook.alpha(BG, 0)},
                new float[]{0, SCRIM_SOLID, 1}, Shader.TileMode.CLAMP));
        return true;
    }

    /** Another scene or weather is shown from now on. */
    void place(SkyLook k) {
        mMotion.place(k);
        if (k.flies && mGlow == null) mGlow = glowSprite();
    }

    /** Firefly halo (prototype box-shadow 0 0 14px 4px rgba(255,214,120,.6)), 48 design px. */
    private static Bitmap glowSprite() {
        Bitmap b = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new RadialGradient(24, 24, 24, new int[]{0x99FFD678, 0x99FFD678, 0x00FFD678}, // theme: sky art
                new float[]{0, 0.2f, 1}, Shader.TileMode.CLAMP));
        c.drawCircle(24, 24, 24, p);
        return b;
    }

    static boolean drawable(SkyRenderer.Frame f) { return f != null && f.sky != null && !f.sky.isRecycled(); }

    /** {@code f} at the second {@code t}, {@code a} of it over {@code from} (null: over the ground colour) while it fades in. */
    void draw(Canvas c, SkyRenderer.Frame f, SkyRenderer.Frame from, double t, float a) {
        c.save();
        c.translate(mOx, mOy);
        c.scale(mS, mS);
        if (a < 1f) {
            if (drawable(from)) {
                sky(c, from, 1f);
                land(c, from, 1f);
            } else {
                c.drawColor(BG);
            }
        }
        SkyLook k = f.look;
        sky(c, f, a);
        stars(c, k, t, a);
        sunAndMoon(c, f, a);
        clouds(c, f, t, a);
        birds(c, k, t, a);
        land(c, f, a);
        masts(c, k, t, a);
        glints(c, k, t, a);
        fog(c, f, t, a);
        fireflies(c, k, t, a);
        if (k.precip == SkyLook.RAIN) rain(c, t, a);
        else if (k.precip == SkyLook.SNOW) snow(c, t, a);
        if (mScrim > 0) c.drawRect(0, mScrimTop, 1920, 1080, mScrimPaint);
        c.restore();
    }

    private void sky(Canvas c, SkyRenderer.Frame f, float a) {
        mBmp.setAlpha(Math.round(255 * a));
        mDst.set(0, 0, 1920, 1080);
        c.drawBitmap(f.sky, null, mDst, mBmp);
    }

    private void land(Canvas c, SkyRenderer.Frame f, float a) {
        if (f.land == null || f.land.isRecycled()) return;
        mBmp.setAlpha(Math.round(255 * a));
        mDst.set(0, f.landTop, 1920, 1080);
        c.drawBitmap(f.land, null, mDst, mBmp);
    }

    private void stars(Canvas c, SkyLook k, double t, float a) {
        if (k.starA <= 0.01f) return;
        mDot.setColor(Theme.Color.WHITE);
        for (int i = 0; i < SkyMotion.STARS; i++) {
            mDot.setAlpha(Math.round(255 * (k.starA * mMotion.star(i, t) * a)));
            c.drawCircle(mMotion.starX[i], mMotion.starY[i], mMotion.starR[i], mDot);
        }
    }

    private void sunAndMoon(Canvas c, SkyRenderer.Frame f, float a) {
        SkyLook k = f.look;
        if (k.sunShow) {
            mDot.setColor(k.sunColor);
            mDot.setAlpha(Math.round(255 * a));
            c.drawCircle(k.sunX, k.sunY, 46, mDot);
        }
        if (k.moonShow && f.moon != null) {
            mBmp.setAlpha(Math.round(255 * k.moonA * a));
            // on whole screen pixels and at the sprite's own pixels (MOON_BOX at the real scale): 1:1, sharp
            float box = f.moon.getWidth() / mS, h = box / 2;
            float x0 = (Math.round(mOx + mS * (k.moonX - h)) - mOx) / mS;
            float y0 = (Math.round(mOy + mS * (k.moonY - h)) - mOy) / mS;
            mDst.set(x0, y0, x0 + box, y0 + box);
            c.drawBitmap(f.moon, null, mDst, mBmp);
        }
    }

    private void clouds(Canvas c, SkyRenderer.Frame f, double t, float a) {
        for (int i = 0; i < f.look.cloudN; i++) {
            Bitmap b = f.clouds[i];
            if (b == null) continue;
            float x = mMotion.cloudX(i, t), y = mMotion.cloudY[i];
            mBmp.setAlpha(Math.round(255 * f.look.cloudA * a));
            mDst.set(x, y, x + SkyRenderer.CLOUD_W, y + SkyRenderer.CLOUD_H);
            c.drawBitmap(b, null, mDst, mBmp);
        }
    }

    /** Now and then a distant flock, not frozen in the air while the animations of the system are off ({@code t} is 0 then). */
    private void birds(Canvas c, SkyLook k, double t, float a) {
        if (!k.birds || t <= 0 || !SkyMotion.birdsFly(t)) return;
        mStroke.setColor(k.birdColor);
        mStroke.setAlpha(Math.round(255 * a));
        mStroke.setStrokeWidth(Theme.Stroke.W2);
        for (int i = 0; i < SkyMotion.BIRDS; i++) {
            float x = mMotion.birdX(i, t), y = mMotion.birdY(i, t, k), s = SkyMotion.wing(i, t);
            mBird.rewind();
            mBird.moveTo(x + 1, y + 7 + 2 * s);
            mBird.quadTo(x + 8, y + 7 - 6 * s, x + 15, y + 7 + s);
            mBird.quadTo(x + 22, y + 7 - 6 * s, x + 29, y + 7 + 2 * s);
            c.drawPath(mBird, mStroke);
        }
    }

    private void masts(Canvas c, SkyLook k, double t, float a) {
        if (!SkyMotion.mastsLit(k)) return;
        float[] l = Scenes.city().lights;
        for (int i = 0; i < l.length; i += 3) {
            float on = SkyMotion.mast(t, l[i + 2]);
            mDot.setColor(0xFFFF4A3D); // theme: sky art
            mDot.setAlpha(Math.round(255 * on * k.windows * a));
            c.drawCircle(l[i], l[i + 1], 2.5f, mDot);
            mDot.setAlpha(Math.round(64 * on * k.windows * a)); // theme: sky art
            c.drawCircle(l[i], l[i + 1], 7, mDot);
        }
    }

    /** Under the sun or the moon on the water. */
    private void glints(Canvas c, SkyLook k, double t, float a) {
        if (k.glintN <= 0) return;
        mDot.setColor(k.glintColor);
        for (int i = 0; i < k.glintN; i++) {
            float y = k.glintTop + i * i * 1.4f + i * 9;
            if (y > k.glintMaxY) break;
            float x = k.glintX + mMotion.glintDx[i];
            mDot.setAlpha(Math.round(255 * (mMotion.glint(i, t) * k.glintA * a)));
            mDst.set(x, y, x + mMotion.glintW[i], y + 3);
            c.drawRoundRect(mDst, Theme.Radius.ART_SKY, Theme.Radius.ART_SKY, mDot);
        }
    }

    private void fog(Canvas c, SkyRenderer.Frame f, double t, float a) {
        SkyLook k = f.look;
        if (f.fog == null) return;
        for (int i = 0; i < k.fogN; i++) {
            float x = -200 - SkyRenderer.FOG_PAD + mMotion.fogDx(i, t), y = k.fogY[i] - SkyRenderer.FOG_PAD;
            mBmp.setAlpha(Math.round(255 * k.fogA[i] * a));
            mDst.set(x, y, x + SkyRenderer.FOG_W, y + SkyRenderer.FOG_H);
            c.drawBitmap(f.fog, null, mDst, mBmp);
        }
    }

    /** On summer nights over the hills. */
    private void fireflies(Canvas c, SkyLook k, double t, float a) {
        if (!k.flies || mGlow == null) return;
        float fa = SkyLook.clamp01((k.dark - 0.4f) / 0.3f) * a;
        for (int i = 0; i < SkyMotion.FLIES; i++) {
            float x = mMotion.flyX(i, t), y = mMotion.flyY(i, t), o = mMotion.flyLight(i, t) * fa;
            mBmp.setAlpha(Math.round(255 * o));
            mDst.set(x - 21, y - 21, x + 27, y + 27);
            c.drawBitmap(mGlow, null, mDst, mBmp);
            mDot.setColor(0xFFFFE9A8); // theme: sky art
            mDot.setAlpha(Math.round(255 * o));
            c.drawCircle(x + 3, y + 3, 3, mDot);
        }
    }

    private void rain(Canvas c, double t, float a) {
        for (int i = 0; i < SkyMotion.DROPS; i++) {
            float x = mMotion.dropX(i, t), y = mMotion.dropY(i, t);
            int j = i * 4;
            mRain[j] = x + 3.5f;
            mRain[j + 1] = y - 17;
            mRain[j + 2] = x - 3.5f;
            mRain[j + 3] = y + 17;
        }
        mStroke.setColor(0xFFD2E1F0); // theme: sky art
        mStroke.setAlpha(Math.round(128 * a)); // theme: sky art
        mStroke.setStrokeWidth(Theme.Stroke.W2);
        c.drawLines(mRain, 0, mRain.length, mStroke);
    }

    private void snow(Canvas c, double t, float a) {
        mDot.setColor(Theme.Color.WHITE);
        for (int i = 0; i < SkyMotion.FLAKES; i++) {
            mDot.setAlpha(Math.round(255 * mMotion.flakeA[i] * a));
            c.drawCircle(mMotion.flakeX(i, t), mMotion.flakeY(i, t), mMotion.flakeR[i], mDot);
        }
    }
}
