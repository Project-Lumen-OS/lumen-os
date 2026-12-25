// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui.page;

import android.content.Context;
import android.util.Log;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowManager;

import org.lumen.ui.LumenTheme;
import org.lumen.ui.theme.Overlays;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

/**
 * The question card in the bottom corner over whatever is on screen, for a service. It is dark and larger than on a page of
 * ours: it lies over a running picture and is read from the couch. The app needs SYSTEM_ALERT_WINDOW.
 */
public final class AskWindow {
    private static final String TAG = "LumenAsk";
    private static final float ZOOM = 1.4f; // theme: the card over a picture against the card on a page

    private AskWindow() {}

    public static Ask card(Context c) {
        return new Ask(c, LumenTheme.DARK, ZOOM);
    }

    /**
     * Shows a card that already has its question; the window goes with the card. {@code keys}: it takes the keys, without
     * them they stay with the app below. False when Android refused the window: then nothing is on screen, and nobody is told.
     */
    public static boolean show(Ask ask, String name, boolean keys) {
        Context c = ask.getContext();
        WindowManager wm = c.getSystemService(WindowManager.class);
        int wrap = ViewGroup.LayoutParams.WRAP_CONTENT, flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;
        WindowManager.LayoutParams lp = keys ? Overlays.panel(wrap, wrap, flags) : Overlays.passive(c, wrap, wrap, flags);
        lp.gravity = Gravity.BOTTOM | Gravity.END;
        lp.x = lp.y = Ui.px(c, Theme.Space.EDGE);
        lp.setTitle(name);
        ask.host(() -> wm.removeViewImmediate(ask), true);
        try {
            wm.addView(ask, lp);
        } catch (RuntimeException e) {
            Log.w(TAG, name + ": " + e);
            ask.host(null, true);
            return false;
        }
        ask.focus();
        return true;
    }
}
