// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.sky;

import android.content.res.Resources;
import android.os.Handler;
import android.os.Looper;
import android.service.dreams.DreamService;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.lumen.home.R;
import org.lumen.home.weather.Weather;
import org.lumen.ui.Palette;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Theme.Alpha;
import org.lumen.ui.theme.Theme.Color;
import org.lumen.ui.theme.Theme.Space;

/**
 * Lumen screensaver (prototype D_Saver): the living sky ({@link SkyView}) full screen, a big
 * clock (Prata) and the date with the temperature bottom-left ({@link DreamClock}, shared with the Photos
 * screensaver), the scene name bottom-right. Place and weather come from what Home already has ({@link SkyEnv},
 * no network). After 5 minutes everything dims to 55 %. Not interactive: any key wakes the projector (DreamService
 * default).
 */
public class SkyDreamService extends DreamService {
    private static final int BG = Color.NIGHT_BG;
    private static final int CAPTION = Palette.alpha(Color.NIGHT_TEXT, Alpha.MUTED_SKY);  // text over the bottom scrim
    private static final long DIM_AFTER_MS = 5 * 60_000L, DIM_MS = 4000;
    private static final float DIM_ALPHA = Alpha.DIM_SKY;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT, MATCH = ViewGroup.LayoutParams.MATCH_PARENT;

    /** The names of the scenes, in the order of {@link SkyLook#IDS}. */
    private static final int[] SCENES = {R.string.sky_scene_mountains, R.string.sky_scene_sea, R.string.sky_scene_hills, R.string.sky_scene_city,
            R.string.sky_scene_dunes, R.string.sky_scene_forest};

    private final Handler mH = new Handler(Looper.getMainLooper());
    private final double[] mLoc = new double[2];
    private SkyView mSky;
    private DreamClock mClock;
    private TextView mCaption;
    private View mDim;

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        setInteractive(false);
        setFullscreen(true);
        setScreenBright(true);

        Resources res = getResources();
        DisplayMetrics dm = res.getDisplayMetrics();
        float scale = Math.max(dm.widthPixels, dm.heightPixels) / 1920f;

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        mSky = new SkyView(this);
        mSky.setScrim(DreamClock.SCRIM); // D_Saver: 0.7 at the bottom
        mSky.setScene(SkySettings.scene(this));
        env(reading()); // before the first render, so it is already the right place and weather
        root.addView(mSky, new FrameLayout.LayoutParams(MATCH, MATCH));

        mClock = new DreamClock(this, scale);
        mClock.addTo(root);

        mCaption = new TextView(this);
        mClock.style(mCaption, Theme.Text.CAPTION, true, CAPTION);
        FrameLayout.LayoutParams capl = new FrameLayout.LayoutParams(WRAP, WRAP,
                Gravity.BOTTOM | Gravity.END);
        capl.setMarginEnd(mClock.px(Space.EDGE_SKY_CAPL_A));
        capl.bottomMargin = mClock.px(Space.EDGE_SKY_CAPL);
        root.addView(mCaption, capl);

        mDim = new View(this);
        mDim.setBackgroundColor(BG);
        mDim.setAlpha(0f);
        root.addView(mDim, new FrameLayout.LayoutParams(MATCH, MATCH));
        setContentView(root);
    }

    @Override
    public void onDreamingStarted() {
        super.onDreamingStarted();
        if (mSky == null) return;
        mSky.setPaused(false);
        mDim.animate().cancel();
        mDim.setAlpha(0f);
        mMinute.run();
        mH.postDelayed(mDimRun, DIM_AFTER_MS);
    }

    @Override
    public void onDreamingStopped() {
        mH.removeCallbacksAndMessages(null);
        if (mSky != null) mSky.setPaused(true);
        super.onDreamingStopped();
    }

    @Override
    public void onDetachedFromWindow() {
        mH.removeCallbacksAndMessages(null);
        super.onDetachedFromWindow();
    }

    private final Runnable mDimRun = () -> {
        if (mDim != null) mDim.animate().alpha(DIM_ALPHA).setDuration(DIM_MS).start();
    };

    /** Every minute, on the minute: place, weather, date line and scene name. */
    private final Runnable mMinute = new Runnable() {
        @Override
        public void run() {
            update();
            long now = System.currentTimeMillis();
            mH.postDelayed(this, 60_000L - now % 60_000L + 200);
        }
    };

    /** Place and weather (the reading read once per minute, also for the temperature). */
    private void env(Weather.Now n) {
        if (SkyEnv.location(this, mLoc)) mSky.setLocation(mLoc[0], mLoc[1]);
        mSky.setWeather(SkyEnv.weather(n));
    }

    private Weather.Now reading() {
        try {
            return Weather.current(this);
        } catch (Throwable t) {
            return null;
        }
    }

    private void update() {
        if (mSky == null) return;
        Weather.Now n = reading();
        env(n);
        mClock.update(n);
        mCaption.setText(SCENES[mSky.sceneNow()]);
    }
}
