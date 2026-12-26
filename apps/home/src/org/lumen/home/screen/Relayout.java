// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.screen;

import android.os.Handler;
import android.view.View;

import org.lumen.home.data.HomeData;
import org.lumen.home.ui.Theme;
import org.lumen.ui.theme.Theme.Motion;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * A new layout (a look, a switch, rows, a restored backup): the rows, the shelf and the clock fade out, data for the new
 * layout loads meanwhile, the screen is built ONCE with it and fades in.
 */
final class Relayout {
    /** Without fresh data in this time the shown data is laid out anew. */
    private static final long WAIT_MS = 1200;

    private final Handler mMain;
    private final View[] mParts;
    private final BooleanSupplier mShown;
    private final Consumer<HomeData> mBuild;
    private boolean mRunning, mOut, mFadeIn;
    private HomeData mNext;
    private int mSeq;

    /** {@code parts} fade; {@code shown}: Home is on screen; {@code build} makes the new screen. */
    Relayout(Handler main, View[] parts, BooleanSupplier shown, Consumer<HomeData> build) {
        mMain = main;
        mParts = parts;
        mShown = shown;
        mBuild = build;
    }

    /** The old screen goes; {@code now} says what it shows, in case nothing newer comes. */
    void start(Supplier<HomeData> now) {
        final int seq = ++mSeq;
        mNext = null;
        mOut = !animated();
        mRunning = true;
        if (!mOut) {
            long out = Motion.THEME / 2;
            for (View v : mParts) v.animate().alpha(0f).setDuration(out).setInterpolator(Theme.EMPHASIZED).start();
            mMain.postDelayed(() -> {
                if (seq != mSeq) return;
                mOut = true;
                build();
            }, out);
        }
        mMain.postDelayed(() -> {
            if (seq != mSeq || !mRunning || mNext != null) return;
            mNext = now.get();
            build();
        }, WAIT_MS);
    }

    /** Fresh data: true when a new layout waits for it, which is then built also when the data is the same. */
    boolean take(HomeData d) {
        if (!mRunning) return false;
        mNext = d;
        build();
        return true;
    }

    /** {@code d} waits here until the old screen has faded out. */
    boolean holds(HomeData d) {
        return mNext == d;
    }

    /** Builds the screen once it faded out and its data is there. */
    private void build() {
        if (!mRunning || !mOut || mNext == null) return;
        HomeData d = mNext;
        mRunning = false;
        mNext = null;
        mFadeIn = animated();
        mBuild.accept(d);
    }

    private boolean animated() {
        return Theme.animations() && mShown.getAsBoolean();
    }

    /** The screen was built: its parts fade in after a new layout, and are there at once after anything else. */
    void in() {
        boolean fade = mFadeIn && Theme.animations();
        mFadeIn = false;
        for (View v : mParts) {
            v.animate().cancel();
            if (fade) v.animate().alpha(1f).setDuration(Motion.THEME).setInterpolator(Theme.EMPHASIZED).start();
            else v.setAlpha(1f);
        }
    }
}
