// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.screen;

import android.content.Context;
import android.os.Handler;
import android.text.format.DateFormat;
import android.util.Log;

import org.lumen.home.App;
import org.lumen.home.R;
import org.lumen.home.model.Greeting;
import org.lumen.home.model.Lanes;
import org.lumen.home.ui.CalmView;
import org.lumen.home.ui.StatusView;
import org.lumen.home.weather.Weather;
import org.lumen.home.weather.WeatherDue;
import org.lumen.home.weather.Wmo;

import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/** The time, the day and the weather, in the corner ({@link StatusView}) and in the block of the big clock ({@link CalmView}). */
public final class ClockAndWeather {
    private final Context mContext;
    private final App mApp;
    private final Handler mMain;
    private final StatusView mCorner;
    private final CalmView mBig;
    private Weather.Now mReading;
    private boolean mStarted;
    private final Runnable mTick = this::tick;

    public ClockAndWeather(Context c, App app, Handler main, StatusView corner, CalmView big) {
        mContext = c;
        mApp = app;
        mMain = main;
        mCorner = corner;
        mBig = big;
    }

    /** Home is on screen: the clock goes, and the weather follows it. */
    public void start() {
        mStarted = true;
        refresh();
        tick();
    }

    public void stop() {
        mStarted = false;
        mMain.removeCallbacks(mTick);
    }

    // ------------------------------------------------------------------ the clock

    /** The time of now, and again when the next minute begins. */
    public void tick() {
        mMain.removeCallbacks(mTick);
        Date now = new Date();
        String clock = DateFormat.format(DateFormat.is24HourFormat(mContext) ? "H:mm" : "h:mm", now).toString();
        mCorner.setClock(clock);
        String day = DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEdMMMM"), now).toString();
        mBig.set(mContext.getString(greeting()), clock, capital(day));
        if (!mStarted) return;
        mMain.postDelayed(mTick, 60_000 - System.currentTimeMillis() % 60_000 + 50);
        // the reading follows the clock while Home is shown: a sleep and a wake with Home on screen bring no start
        if (on() && WeatherDue.tick(Weather.forecastTime(mContext), System.currentTimeMillis())) refresh();
    }

    private static int greeting() {
        switch (Greeting.of(Calendar.getInstance().get(Calendar.HOUR_OF_DAY))) {
            case Greeting.MORNING: return R.string.greet_morning;
            case Greeting.DAY: return R.string.greet_day;
            case Greeting.EVENING: return R.string.greet_evening;
            default: return R.string.greet_night;
        }
    }

    private static String capital(String s) {
        return s.isEmpty() ? s : s.substring(0, 1).toUpperCase(Locale.getDefault()) + s.substring(1);
    }

    // ------------------------------------------------------------------ the weather

    /** The user wants it, and Home may read what is stored about it (not before the unlock). */
    private boolean on() {
        return mApp.gate().unlocked() && mApp.prefs().weatherOn();
    }

    /** The reading of the last start, unless there is one already. */
    public void first(Weather.Now n) {
        if (n != null && mReading == null) mReading = n;
        show();
    }

    /** The stored reading at once, and a new one when it is due. */
    public void refresh() {
        if (!mApp.gate().unlocked()) return;
        if (!on()) {
            mReading = null;
            show();
            return;
        }
        final Context c = mContext.getApplicationContext();
        // a request that still waits for a blocked server is not stacked again
        mApp.lanes().post(Lanes.LOAD, () -> post(Weather.current(c)));
        mApp.lanes().once(Lanes.NET, "weather", () -> {
            try {
                if (!Weather.refresh(c, false, false)) return;
            } catch (Throwable t) {
                Log.w(App.TAG, "weather: " + t);
                return;
            }
            post(Weather.current(c));
        });
    }

    /** Shows a reading unless a newer one is already shown (the two lanes may answer in either order). */
    private void post(Weather.Now n) {
        mMain.post(() -> {
            if (n != null && mReading != null && n.time < mReading.time) return;
            mReading = n;
            show();
        });
    }

    public void show() {
        Weather.Now n = on() ? mReading : null;
        if (n == null || n.temp == null) {
            mCorner.setWeather(0, null);
            mBig.setWeather(0, null);
            return;
        }
        int icon = Wmo.icon(n.code, n.day);
        mCorner.setWeather(icon, n.temp);
        mBig.setWeather(icon, capital(mContext.getString(Wmo.label(n.code))) + ", " + n.temp);
    }
}
