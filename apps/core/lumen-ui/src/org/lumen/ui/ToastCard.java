// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;

import org.lumen.ui.theme.Overlays;

/**
 * The notice card of {@link TvFocus#toast} in an overlay window of the app ({@link ToastRule.Way#CARD}): the place,
 * the fade and the time of the system toast (bottom centre, Animation_Toast, 2 s or 3.5 s), never focusable, so the
 * keys stay with the screen or panel below. A new card replaces the one on screen. The window is the theme's passive
 * overlay ({@link Overlays#passive}: full colour, trusted when the app holds INTERNAL_SYSTEM_WINDOW). Main thread.
 */
final class ToastCard {
    static final String TITLE = "LumenToast";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Runnable HIDE = ToastCard::hide;
    private static View shown;

    private ToastCard() {}

    /** Shows {@code card} for {@code ms}; false when the window could not be added (then nothing is on screen). */
    static boolean show(Context app, View card, int bottom, long ms) {
        hide();
        WindowManager.LayoutParams lp = Overlays.passive(app, ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN);
        lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lp.y = bottom;
        lp.windowAnimations = android.R.style.Animation_Toast;
        lp.setTitle(TITLE);
        try {
            app.getSystemService(WindowManager.class).addView(card, lp);
        } catch (Throwable t) {
            Log.w(TvFocus.TAG, "card window: " + t);
            return false;
        }
        shown = card;
        MAIN.postDelayed(HIDE, ms);
        return true;
    }

    /** Takes the card on screen away (with the toast's fade). */
    static void hide() {
        MAIN.removeCallbacks(HIDE);
        View v = shown;
        shown = null;
        if (v == null) return;
        try {
            v.getContext().getSystemService(WindowManager.class).removeView(v);
        } catch (Throwable t) {
            Log.w(TvFocus.TAG, "card remove: " + t);
        }
    }
}
