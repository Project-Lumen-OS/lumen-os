// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.sky;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import android.view.Choreographer;
import android.view.View;

import org.lumen.ui.theme.Theme;

import java.util.TimeZone;

/**
 * The living sky of the screensaver (prototype D_Live): a vector landscape under a sky driven by the real sun and moon at the given
 * place ({@link org.lumen.ui.SolarCalc}), its colours keyed by the sun elevation, tinted by season and weather ({@link SkyLook}). This
 * view decides when a picture is made and when it is drawn, {@link SkyRenderer} makes it, {@link SkyPainter} draws it.
 *
 * Cost model (MT9681): the sky, the land and the sprites are rendered once a minute (and on size,
 * scene, weather or place changes) on a background thread into a fresh set of bitmaps (~8.4 MB at
 * 1080p, 12.1 MB at 2K, 22.7 MB at 4K: the soft layers keep their 1080p size, the land and the moon
 * follow the real pixels, {@link SkyRenderer#frameBytes}); the previous set is freed once it is off
 * screen, so two exist only while rendering or crossfading (peak ~17 / 24 / 45 MB plus the GPU copy of
 * the shown one). A frame only blits them and moves a few particles with preallocated state. Frames come from the Choreographer
 * at the rate the visible motion needs ({@link SkyMotion#fps}: 8..30 fps, vsync multiples at 60 Hz); with nothing moving a 1 s
 * tick only watches the clock. Everything stops while paused, hidden or detached; bitmaps are freed on detach and 20 s after the
 * window is hidden. With system animations off the particles stand still.
 */
public final class SkyView extends View {
    /** The scene of the day ({@link SkyLook#autoScene}) in place of one of {@link SkyLook#IDS}. */
    static final String AUTO = "auto";

    private static final String TAG = "LumenSky";
    private static final long FADE_MS = Theme.Motion.MS700;
    private static final long RELEASE_HIDDEN_MS = 20_000;
    private static final long BACK_GRACE_MS = 120;   // a swapped-out frame may still be on screen
    private static final long RETRY_MS = 10_000;     // after a failed render (out of memory, ...)

    private static Handler sWorker;

    private static synchronized Handler worker() {
        if (sWorker == null) {
            HandlerThread t = new HandlerThread("lumen-sky", Process.THREAD_PRIORITY_BACKGROUND);
            t.start();
            sWorker = new Handler(t.getLooper());
        }
        return sWorker;
    }

    // ------------------------------------------------------------------ settings
    private double mLat = 55.75, mLon = 37.62;
    private int mWeather = SkyLook.CLEAR;
    private String mScene = AUTO;
    private boolean mPaused;

    // ------------------------------------------------------------------ frames
    private final SkyRenderer mRenderer = new SkyRenderer();   // render thread only
    private final SkyPainter mPainter = new SkyPainter();
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private SkyRenderer.Frame mFront, mBack, mFadeFrom;
    private long mFadeStart;
    private boolean mInFlight, mBackFree = true, mWantRender, mDirty;
    private long mRetryAt;
    private int mGeneration;
    private int mBuiltScene = -1, mBuiltWeather = -1;

    // ------------------------------------------------------------------ state
    private boolean mAttached, mWinVisible = true, mActive, mFramePosted, mTickPosted;
    private float mRenderScale = 1;
    private final long mT0 = SystemClock.uptimeMillis();

    public SkyView(Context c) {
        super(c);
        setWillNotDraw(false);
    }

    /** Place for the sun and moon (degrees). Default Moscow until set. */
    public void setLocation(double latDeg, double lonDeg) {
        if (Double.isNaN(latDeg) || Double.isNaN(lonDeg)) return;
        latDeg = Math.max(-89.9, Math.min(89.9, latDeg));
        if (Math.abs(latDeg - mLat) < 0.01 && Math.abs(lonDeg - mLon) < 0.01) return;
        mLat = latDeg;
        mLon = lonDeg;
        changed();
    }

    /** One of {@link SkyLook#CLEAR} .. {@link SkyLook#OVERCAST}. */
    public void setWeather(int weather) {
        if (weather == mWeather) return;
        mWeather = weather;
        changed();
    }

    /** {@link #AUTO} or one of {@link SkyLook#IDS}. */
    public void setScene(String scene) {
        if (scene.equals(mScene)) return;
        mScene = scene;
        changed();
    }

    /** Freezes all animation. */
    public void setPaused(boolean paused) {
        if (paused == mPaused) return;
        mPaused = paused;
        updateActive();
    }

    /** Darkening at the bottom for what is read there, 0..1: solid for its lower 44 %, then fading, over 620 design px times the strength. */
    public void setScrim(float strength) {
        if (mPainter.scrim(strength)) invalidate();
    }

    /** The scene shown now ({@link #AUTO} resolved for today), an index of {@link SkyLook#IDS}. */
    public int sceneNow() {
        return resolveScene(System.currentTimeMillis());
    }

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        mAttached = true;
        mWinVisible = getWindowVisibility() == VISIBLE;
        updateActive();
    }

    @Override
    protected void onDetachedFromWindow() {
        mAttached = false;
        updateActive();
        release();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        mWinVisible = visibility == VISIBLE;
        mMain.removeCallbacks(mReleaseHidden);
        if (!mWinVisible) mMain.postDelayed(mReleaseHidden, RELEASE_HIDDEN_MS);
        updateActive();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        updateActive();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        // the renderer keeps the soft layers at 1080p's size and draws the crisp ones at this scale
        float rs = mPainter.resize(w, h);
        if (Math.abs(rs - mRenderScale) > 0.01f || mFront == null) {
            mRenderScale = rs;
            changed();
        }
        updateActive();
    }

    private final Runnable mReleaseHidden = this::release;

    private void updateActive() {
        if (mMain == null) return; // called back from View's constructor, fields not set yet
        boolean act = mAttached && mWinVisible && isShown() && !mPaused && getWidth() > 0 && getHeight() > 0;
        if (act == mActive) return;
        mActive = act;
        if (act) {
            mMain.removeCallbacks(mReleaseHidden);
            if (mFront == null || mDirty || minuteChanged()) requestRender();
            schedule();
        } else {
            stopCallbacks();
        }
    }

    private void changed() {
        mDirty = true;
        if (mActive) requestRender();
    }

    /** Frees the bitmaps; the next activation renders again (fading in). */
    private void release() {
        mMain.removeCallbacks(mReleaseHidden);
        mMain.removeCallbacks(mFreeBack);
        mMain.removeCallbacks(mRetry);
        mRetryAt = 0;
        mGeneration++;   // an in-flight render is dropped (and its frame freed) when it returns
        if (mFront != null) mFront.recycle();
        if (mBack != null && !mInFlight) mBack.recycle();
        if (mFadeFrom != null && mFadeFrom != mBack) mFadeFrom.recycle();
        mFront = null;
        if (!mInFlight) mBack = null;
        mFadeFrom = null;
        mBackFree = true;
        mBuiltScene = -1;
        mDirty = true;
    }

    // ------------------------------------------------------------------ rendering

    private int resolveScene(long utc) {
        int i = SkyLook.sceneIndex(mScene);
        if (i >= 0) return i;
        long local = utc + TimeZone.getDefault().getOffset(utc);
        return SkyLook.autoScene(Math.floorDiv(local, 86_400_000L));
    }

    private boolean minuteChanged() {
        return mFront != null && Math.floorDiv(System.currentTimeMillis(), 60_000L) != mFront.minute;
    }

    private void requestRender() {
        if (!mActive) {
            mDirty = true;
            return;
        }
        if (mInFlight || !mBackFree) {
            mWantRender = true;
            return;
        }
        if (SystemClock.uptimeMillis() < mRetryAt) {
            mDirty = true;
            return;
        }
        mWantRender = false;
        mDirty = false;
        mInFlight = true;
        if (mBack == null) mBack = new SkyRenderer.Frame();
        final SkyRenderer.Frame back = mBack;
        final SkyRenderer.Params p = new SkyRenderer.Params();
        p.utc = System.currentTimeMillis();
        p.tzOffset = TimeZone.getDefault().getOffset(p.utc);
        p.lat = mLat;
        p.lon = mLon;
        p.scene = resolveScene(p.utc);
        p.weather = mWeather;
        p.scale = mRenderScale;
        final int gen = mGeneration;
        worker().post(() -> {
            boolean ok = false;
            try {
                mRenderer.render(back, p);
                ok = true;
            } catch (Throwable t) {
                Log.w(TAG, "sky render failed: " + t);
            }
            final boolean done = ok;
            mMain.post(() -> onRendered(back, done, gen));
        });
    }

    private void onRendered(SkyRenderer.Frame f, boolean ok, int gen) {
        mInFlight = false;
        if (gen != mGeneration) {
            f.recycle();
            if (mBack == f) mBack = null;
            if (mActive && (mWantRender || mDirty || mFront == null)) requestRender();
            return;
        }
        if (!ok) {
            mDirty = true;
            mRetryAt = SystemClock.uptimeMillis() + RETRY_MS;
            mMain.removeCallbacks(mRetry);
            mMain.postDelayed(mRetry, RETRY_MS);
            return;
        }
        SkyRenderer.Frame old = mFront;
        mFront = f;
        mBack = old;
        f.prepareToDraw();
        SkyLook k = f.look;
        boolean structural = k.scene != mBuiltScene || k.weather != mBuiltWeather;
        if (structural) {
            mBuiltScene = k.scene;
            mBuiltWeather = k.weather;
            mPainter.place(k);
        }
        if (old == null || structural) {
            mFadeFrom = old;   // null: fade in from the ground colour
            mFadeStart = SystemClock.uptimeMillis();
        }
        mBackFree = false;
        mMain.removeCallbacks(mFreeBack);
        mMain.postDelayed(mFreeBack, mFadeStart > 0 ? FADE_MS + BACK_GRACE_MS : BACK_GRACE_MS);
        invalidate();
        schedule();
        if (mWantRender) requestRender();
    }

    private final Runnable mRetry = () -> {
        if (mActive) requestRender();
    };

    private final Runnable mFreeBack = this::freeBack;

    /**
     * The swapped-out frame is off screen (and the crossfade over): free its bitmaps (the next render
     * allocates new ones, so only one set is kept between minutes) and let the next render use it.
     */
    private void freeBack() {
        if (mFadeStart > 0 && SystemClock.uptimeMillis() - mFadeStart < FADE_MS) {
            mMain.postDelayed(mFreeBack, BACK_GRACE_MS);
            return;
        }
        mFadeStart = 0;
        mFadeFrom = null;
        if (mBack != null) mBack.recycle();
        mBackFree = true;
        // paused mid-fade, no frame clock runs: draw the finished frame once, so the screen does not
        // keep a half crossfade and the last display list lets go of the freed set
        invalidate();
        if (mWantRender || mDirty) requestRender();
    }

    // ------------------------------------------------------------------ frame clock

    private final Choreographer.FrameCallback mFrameCb = frameTimeNanos -> {
        mFramePosted = false;
        if (!mActive) return;
        if (minuteChanged() && !mInFlight) requestRender();
        invalidate();
        schedule();
    };

    private final Runnable mTick = () -> {
        mTickPosted = false;
        if (!mActive) return;
        if (minuteChanged() && !mInFlight) requestRender();
        schedule();
    };

    private void schedule() {
        if (!mActive || mFront == null) return;
        int fps = fps();
        if (fps > 0) {
            if (mTickPosted) {
                mMain.removeCallbacks(mTick);
                mTickPosted = false;
            }
            if (!mFramePosted) {
                mFramePosted = true;
                Choreographer.getInstance().postFrameCallbackDelayed(mFrameCb, Math.max(0, 1000 / fps - 10));
            }
        } else if (!mTickPosted && !mFramePosted) {
            mTickPosted = true;
            mMain.postDelayed(mTick, 1000);
        }
    }

    private void stopCallbacks() {
        if (mFramePosted) Choreographer.getInstance().removeFrameCallback(mFrameCb);
        mFramePosted = false;
        mMain.removeCallbacks(mTick);
        mTickPosted = false;
    }

    /** Frames per second that a fade or the visible motion needs; 0 = nothing moves (1 s clock tick only). */
    private int fps() {
        if (mFadeStart > 0) return 30;
        return ValueAnimator.areAnimatorsEnabled() ? SkyMotion.fps(mFront.look, seconds()) : 0;
    }

    /** The clock of the motion. It stands at 0 while the animations of the system are off. */
    private double seconds() {
        return ValueAnimator.areAnimatorsEnabled() ? (SystemClock.uptimeMillis() - mT0) / 1000.0 : 0;
    }

    private float fadeAlpha() {
        return mFadeStart <= 0 ? 1f : Math.min(1f, (SystemClock.uptimeMillis() - mFadeStart) / (float) FADE_MS);
    }

    @Override
    protected void onDraw(Canvas c) {
        if (SkyPainter.drawable(mFront)) mPainter.draw(c, mFront, mFadeFrom, seconds(), fadeAlpha());
        else c.drawColor(SkyPainter.BG);
    }
}
