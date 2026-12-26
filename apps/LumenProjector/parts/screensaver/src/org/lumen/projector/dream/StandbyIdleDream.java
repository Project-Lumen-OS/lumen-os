// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.dream;

import android.graphics.drawable.ColorDrawable;
import android.os.Looper;
import android.os.SystemClock;
import android.service.dreams.DreamService;
import android.util.Log;
import android.view.View;

import org.lumen.projector.SafeHandler;
import org.lumen.projector.power.PowerActions;
import org.lumen.ui.theme.Theme;

/**
 * The black "screensaver" that is active while the user has the screensaver switched off ({@link IdleOwner}). Android starts it at the
 * idle time in place of its own sleep, and it hands over to the sleep of the family at once, which ends it. While something still
 * plays its sound, music without a picture, the sleep waits, at most as long as a screensaver would run ("Standby after"), with the
 * light lowered as for a screensaver.
 *
 * Declared without the DreamService intent-filter, so the TV settings do not list it; DreamManagerService
 * binds it by component (validateDream checks only the BIND_DREAM_SERVICE permission).
 */
public final class StandbyIdleDream extends DreamService {
    private static final String TAG = "LumenIdle";
    private static final long ENTER_DELAY_MS = 200, SOUND_POLL_MS = 60_000;
    /** The family's sleep ends this dream long before (PowerActions.SLEEP_BUSY_MS). If it does not, Android's own sleep follows. */
    private static final long GIVE_UP_MS = 10_000;

    private final SafeHandler mH = new SafeHandler(Looper.getMainLooper(), "idle-dream");
    private long mStartedAt;

    private final Runnable mGiveUp = () -> {
        Log.w(TAG, "the projector did not go to sleep: ending the black screensaver (Android sleep follows)");
        finish();
    };

    private final Runnable mEnter = this::enter;

    private void enter() {
        if (IdleOwner.soundPlays(this) && SystemClock.uptimeMillis() - mStartedAt < IdleOwner.turnOffMs()) {
            Log.i(TAG, "something still plays: the sleep waits");
            Screensaver.dim(null);
            mH.postDelayed(mEnter, SOUND_POLL_MS);
            return;
        }
        mH.postDelayed(mGiveUp, GIVE_UP_MS);
        PowerActions.sleepNow("idle time (screensaver off)");
    }

    private void stop() {
        mH.removeCallbacks(mEnter);
        mH.removeCallbacks(mGiveUp);
    }

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        try {
            setInteractive(false);
            setFullscreen(true);
            setScreenBright(true);
            if (getWindow() != null) getWindow().setBackgroundDrawable(new ColorDrawable(Theme.Color.BLACK));
            View v = new View(this);
            v.setBackgroundColor(Theme.Color.BLACK);
            setContentView(v);
        } catch (Throwable t) {
            Log.e(TAG, "attach", t);
        }
    }

    @Override
    public void onDreamingStarted() {
        super.onDreamingStarted();
        Log.i(TAG, "black screensaver started");
        mStartedAt = SystemClock.uptimeMillis();
        Screensaver.started("black");
        mH.postDelayed(mEnter, ENTER_DELAY_MS);
    }

    @Override
    public void onDreamingStopped() {
        stop();
        super.onDreamingStopped();
    }

    @Override
    public void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }
}
