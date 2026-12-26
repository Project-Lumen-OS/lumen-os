// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.screen;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Process;
import android.os.SystemClock;
import android.os.Trace;
import android.util.Log;

import org.lumen.home.App;
import org.lumen.home.data.HomeData;
import org.lumen.home.model.BootGate;
import org.lumen.home.model.Lanes;
import org.lumen.home.weather.Weather;

import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * The start of Home: the last screen and the last weather reading come from the disk while the views are built, so the first
 * frame already has them. It writes the times of the start into the log.
 */
public final class FirstFrame {
    /** onCreate waits this long at most for the saved screen. */
    private static final long WAIT_MS = 120;

    private final Activity mActivity;
    private final App mApp;
    private final Handler mMain;
    private FutureTask<BootGate.Start<HomeData, Weather.Now>> mSaved;
    private boolean mDrawn, mFresh;

    public FirstFrame(Activity a, App app, Handler main) {
        mActivity = a;
        mApp = app;
        mMain = main;
    }

    /** Starts to read on the data lane. */
    public void read() {
        final Context c = mActivity.getApplicationContext();
        mSaved = new FutureTask<>(() -> {
            Trace.beginSection("home:snapshot");
            try {
                mApp.images(); // the image cache (its folders) is opened here, not on the main thread
                // before the unlock only the saved screen (device protected), no stored weather (credential protected)
                return BootGate.start(mApp.gate().unlocked(), () -> mApp.snapshot().read(), () -> Weather.current(c),
                        (step, t) -> Log.w(App.TAG, "start, " + step + ": " + t));
            } finally {
                Trace.endSection();
            }
        });
        mApp.lanes().post(Lanes.LOAD, mSaved);
        mActivity.getWindow().getDecorView().getViewTreeObserver().registerFrameCommitCallback(() -> mark("first frame", ""));
    }

    /** {@code show} gets what was saved: now when it is there in time, else as soon as it is. */
    public void show(Consumer<BootGate.Start<HomeData, Weather.Now>> show) {
        BootGate.Start<HomeData, Weather.Now> s = null;
        try {
            s = mSaved.get(WAIT_MS, TimeUnit.MILLISECONDS);
        } catch (Throwable ignored) {
            // not ready yet (or unreadable): shown when it is, below
        }
        if (s != null) {
            show.accept(s);
            if (mDrawn) mark("snapshot shown", "before the first frame");
            return;
        }
        mApp.lanes().post(Lanes.LOAD, () -> {
            BootGate.Start<HomeData, Weather.Now> late;
            try {
                late = mSaved.get();
            } catch (Throwable t) {
                return;
            }
            mMain.post(() -> {
                if (mActivity.isDestroyed()) return;
                boolean first = !mDrawn;
                show.accept(late);
                if (first && mDrawn) mark("snapshot shown", "after the first frame");
            });
        });
    }

    /** The screen has real content: the system's "fully drawn" mark, once. */
    public void drawn() {
        if (mDrawn) return;
        mDrawn = true;
        try {
            mActivity.reportFullyDrawn();
        } catch (RuntimeException e) {
            // only a mark for the measurements of the system
        }
    }

    /** Fresh data has come, {@code ms} after it was asked for; {@code same} as what was shown. */
    void fresh(long ms, boolean same) {
        drawn();
        if (mFresh) return;
        mFresh = true;
        mark("fresh data", "load=" + ms + "ms " + (same ? "same as shown" : "bound"));
    }

    /** Startup marks in the log: ms since this process started. */
    private static void mark(String what, String more) {
        long ms = SystemClock.uptimeMillis() - Process.getStartUptimeMillis();
        Log.i(App.TAG, "startup " + what + " +" + ms + "ms" + (more.isEmpty() ? "" : " " + more));
    }
}
