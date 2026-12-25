// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;

import org.lumen.remote.keys.KeyHook;
import org.lumen.ui.theme.Overlays;

/**
 * The autofocus card's own full-screen window for an app without an overlay host (the MT9681 app: X50, TITAN, RS30,
 * MIRA, AURA): a lumen-ui panel window that takes the keys, no window animation. {@link AfCardHost}'s default
 * addCard / removeCard use it; the HalController apps put the card into their OverlayHost instead.
 */
final class AfCardWindow {
    private static final String TAG = "AfCardWindow";

    private AfCardWindow() {}

    static boolean add(Context app, View card, String title) {
        WindowManager wm = app.getSystemService(WindowManager.class);
        WindowManager.LayoutParams lp = Overlays.panel(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.windowAnimations = 0;
        lp.setTitle(title);
        try {
            if (card.getParent() != null) wm.removeViewImmediate(card);
            wm.addView(card, lp);
            KeyHook.front(card, true);        // a Lumen screen in front: no developer overlay takes the keys under it
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "card window", t);
            return false;
        }
    }

    static void remove(Context app, View card) {
        KeyHook.front(card, false);
        try {
            if (card.isAttachedToWindow()) app.getSystemService(WindowManager.class).removeViewImmediate(card);
        } catch (Throwable t) {
            Log.w(TAG, "card window remove: " + t);
        }
    }
}
