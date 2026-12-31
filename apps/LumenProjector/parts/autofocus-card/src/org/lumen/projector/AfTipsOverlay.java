// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.projector.R;
import org.lumen.ui.theme.Overlays;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

/**
 * The projector's autofocus tips on screen ({@link AfTips}, focus event 336): stock AutoFocusingTipsDialog in a passive
 * full-screen overlay window of the app, never focusable, as the stock dialog, so the keys and the
 * picture stay as they are. With imgID 1 the blue pill "Auto focus in progress" (white focus icon and text) sits 56 px
 * above the bottom edge, centred; over it, as stock adds it last, a black layer at the projector's opacity
 * (dust_percent). A show replaces the tips on screen and restarts the 30 s self-cancel; cmd 2 changes the layer of the
 * tips on screen; cmd 0 takes them away. Main thread.
 */
public final class AfTipsOverlay {
    private static final String TAG = "LumenAfTips";
    static final String TITLE = "LumenAfTips";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Runnable AUTO_CANCEL = () -> cancel("auto cancel");
    private static FrameLayout shown;
    private static View layer;

    private AfTipsOverlay() {}

    /** An autofocus of the projector runs, or its tips are still there: they go by themselves. Main thread. */
    public static boolean isShown() { return shown != null; }

    /** A vendor focus event on the main thread: true when it was the tips' (336), handled here. */
    public static boolean onFocusEvent(Context c, int type, String value) {
        if (type != AfTips.EVENT) return false;
        AfTips.Step s = AfTips.step(type, value);
        Log.i(TAG, "336 " + value + ": " + s);
        switch (s.kind) {
            case SHOW:
                show(c, s.pill, s.alpha, AfTips.AUTO_CANCEL_MS);
                break;
            case ALPHA:
                if (layer != null) layer.setBackgroundColor(s.alpha << 24);
                break;
            case CANCEL:
                cancel("cmd 0");
                break;
            default:
                break;
        }
        return true;
    }

    /**
     * Lumen started an autofocus on a model whose projector draws these tips (the family's model data says which): the
     * pill at once, without a layer, for {@link AfTips#STARTED_MS}; the projector's own tips on screen stay as they are.
     */
    public static void started(Context c) {
        if (shown != null) return;
        show(c, true, 0, AfTips.STARTED_MS);
    }

    private static void show(Context c, boolean pill, int alpha, long ms) {
        Context app = c.getApplicationContext();
        cancel(null);
        FrameLayout root = new FrameLayout(app);
        if (pill) {
            FrameLayout.LayoutParams pl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            pl.bottomMargin = Ui.px(app, AfTips.BOTTOM);
            root.addView(pill(app), pl);
        }
        View black = new View(app);
        black.setBackgroundColor(alpha << 24);
        root.addView(black, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        WindowManager.LayoutParams lp = Overlays.passive(app, ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.windowAnimations = 0;
        lp.setTitle(TITLE);
        try {
            app.getSystemService(WindowManager.class).addView(root, lp);
        } catch (Throwable t) {
            Log.w(TAG, "tips window: " + t);
            return;
        }
        shown = root;
        layer = black;
        MAIN.postDelayed(AUTO_CANCEL, ms);
        if (pill) root.announceForAccessibility(app.getString(R.string.lumen_af_in_progress));
    }

    /** Takes the tips away; {@code why} null: a show replaces them (not logged). */
    static void cancel(String why) {
        MAIN.removeCallbacks(AUTO_CANCEL);
        View v = shown;
        shown = null;
        layer = null;
        if (v == null) return;
        if (why != null) Log.i(TAG, "tips closed (" + why + ")");
        try {
            v.getContext().getSystemService(WindowManager.class).removeViewImmediate(v);
        } catch (Throwable t) {
            Log.w(TAG, "tips remove: " + t);
        }
    }

    /** Stock tipsCell: a round pill, the white focus icon, the text 12 px right of it. */
    private static View pill(Context app) {
        LinearLayout p = new LinearLayout(app);
        p.setOrientation(LinearLayout.HORIZONTAL);
        p.setGravity(Gravity.CENTER_VERTICAL);
        p.setPadding(Ui.px(app, AfTips.PAD_L), Ui.px(app, AfTips.PAD_T), Ui.px(app, AfTips.PAD_R),
                Ui.px(app, AfTips.PAD_B));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(AfTips.PILL_COLOR);
        bg.setCornerRadius(Ui.pxf(app, AfTips.CORNER));
        p.setBackground(bg);
        ImageView icon = new ImageView(app);
        icon.setImageResource(R.drawable.lumen_ic_focus);
        icon.setColorFilter(Theme.Color.WHITE);
        int s = Ui.px(app, AfTips.ICON);
        p.addView(icon, new LinearLayout.LayoutParams(s, s));
        TextView t = new TextView(app);
        t.setText(R.string.lumen_af_in_progress);
        Ui.text(t, Theme.Text.AF_TIPS, Theme.Color.WHITE);
        t.setMaxWidth(Ui.px(app, AfTips.TEXT_MAX_W));
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.leftMargin = Ui.px(app, AfTips.GAP);
        p.addView(t, tl);
        return p;
    }
}
