// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.ui.theme.Overlays;
import org.lumen.ui.theme.Theme;

/**
 * The full-screen notice of the last install step (Finish, 2026-12-02): "Finishing the update", do not switch the
 * input or change the picture, over whatever is on the screen (a film, an HDMI source, Lumen Home), for the seconds the
 * last copy takes and never during the install itself. An app overlay window that takes every key a window can get
 * (the global keys are held by the projector app, apps/core/lumen-remote UpdateHold), so nothing under it moves; the
 * power key still works (the system handles it before any window). It does not start an activity, so the app or input
 * under it keeps running unchanged. Without the overlay permission the step runs without the notice.
 */
final class FinishScreen {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Context c;
    private View view;
    private boolean hidden;

    private FinishScreen(Context c) { this.c = c.getApplicationContext(); }

    /** Shows the notice (on the main thread); any thread. */
    static FinishScreen show(Context c) {
        FinishScreen s = new FinishScreen(c);
        s.main.post(s::add);
        return s;
    }

    /** Removes the notice (on the main thread), also when it was not up yet; any thread. */
    void hide() { main.post(this::remove); }

    private void add() {
        if (hidden || view != null) return;
        try {
            FrameLayout root = new FrameLayout(c);
            root.setBackground(Ui.page());
            LinearLayout col = new LinearLayout(c);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            int padH = Ui.px(c, Theme.Space.PAGE_PAD_H), padV = Ui.px(c, Theme.Space.PAGE_PAD_V);
            col.setPadding(padH, padV, padH, padV);
            TextView title = Ui.text(c, c.getString(R.string.fin_title), Ui.TITLE, Ui.TEXT);
            title.setGravity(Gravity.CENTER);
            TextView body = Ui.text(c, c.getString(R.string.fin_body), Ui.BODY, Ui.DIM);
            body.setGravity(Gravity.CENTER);
            body.setPadding(0, Ui.px(c, Theme.Space.TITLE_GAP), 0, 0);
            col.addView(title, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
            col.addView(body, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
            root.addView(col, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
            // every key a window gets is held here for these seconds (Back too: the step cannot be left)
            root.setFocusable(true);
            root.setFocusableInTouchMode(true);
            root.setOnKeyListener((v, code, e) -> true);
            WindowManager.LayoutParams lp = Overlays.panel(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_FULLSCREEN | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            lp.setTitle("LumenUpdateFinishing");
            c.getSystemService(WindowManager.class).addView(root, lp);
            root.requestFocus();
            view = root;
            Log.i(Ota.TAG, "finishing notice shown");
        } catch (Throwable t) {
            Log.w(Ota.TAG, "finishing notice not shown (the step runs without it): " + t);
        }
    }

    private void remove() {
        hidden = true;
        if (view == null) return;
        try {
            c.getSystemService(WindowManager.class).removeView(view);
        } catch (Throwable t) {
            Log.w(Ota.TAG, "finishing notice: " + t);
        }
        view = null;
    }
}
