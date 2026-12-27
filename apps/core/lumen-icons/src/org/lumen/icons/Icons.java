// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.icons;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;

/**
 * The Lumen icons in views (README.md). An icon view never takes the focus and draws in the state of its row
 * (duplicateParentState): white on the focused accent row, grey when the row is disabled, the text colour otherwise.
 */
public final class Icons {
    /** The size of a mark at the end of a list row, in dp (the stock rows draw their marks at 24 dp). */
    public static final int ROW_DP = 24;

    private Icons() {}

    /** An icon of this set at {@code dp}, tinted by the state of its row ({@code R.color.lumen_icon_tint}). */
    public static ImageView view(Context c, int icon, int dp) {
        ImageView v = new ImageView(c);
        v.setFocusable(false);
        v.setDuplicateParentStateEnabled(true);
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        v.setImageResource(icon);
        int px = px(c, dp);
        v.setLayoutParams(new LinearLayout.LayoutParams(px, px));
        return v;
    }

    /** The same, in the given colours (a row whose text has its own colours: the icon follows the text). */
    public static ImageView view(Context c, int icon, int dp, ColorStateList tint) {
        ImageView v = view(c, icon, dp);
        v.setImageTintList(tint);
        return v;
    }

    /** A drawable of this set in one colour (a canvas or a span draws it). */
    public static Drawable drawable(Context c, int icon, int color) {
        Drawable d = c.getDrawable(icon).mutate();
        d.setTintList(ColorStateList.valueOf(color));
        return d;
    }

    /** The icon of a step or check state. */
    public static int statusIcon(IconStatus s) {
        switch (s) {
            case RUNNING: return R.drawable.lumen_ic_progress;
            case DONE: return R.drawable.lumen_ic_check_circle;
            case FAILED: return R.drawable.lumen_ic_error;
            case WARN: return R.drawable.lumen_ic_warning;
            case INFO: return R.drawable.lumen_ic_info;
            default: return R.drawable.lumen_ic_pending;
        }
    }

    public static int px(Context c, float dp) {
        return Math.round(dp * c.getResources().getDisplayMetrics().density);
    }
}
