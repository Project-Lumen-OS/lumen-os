// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.util.Log;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.projector.R;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.projector.ui.PanelTheme;
import org.lumen.ui.theme.Theme.Radius;
import org.lumen.ui.theme.Theme.Space;

/**
 * What the geometry cards (corners, zoom and shift, rotation) have in common: who may stop them from opening, the full-screen
 * window and the card. The picture edge behind a card is the stock frame, org.lumen.projector.panel.EdgeFrameView (lumen-menu).
 */
final class EdgeGrid {
    private EdgeGrid() {}

    /** Why no card opens now: something without a card has the motors. 0 = nothing; another card is no reason, it closes. */
    static int taken() {
        GeometryOwner.Refusal why = GeometryOwner.refusal();
        return why == null ? 0 : why == GeometryOwner.Refusal.KEYSTONE ? R.string.lumen_auto_keystone_is_running_try : R.string.lumen_the_lens_is_moving;
    }

    static WindowManager.LayoutParams fullscreen(Context c, String tag) {
        WindowManager.LayoutParams lp = OverlayHost.fullscreenParams();
        try {
            android.graphics.Point real = new android.graphics.Point();
            c.getSystemService(WindowManager.class).getDefaultDisplay().getRealSize(real);
            if (real.x > 0 && real.y > 0) { lp.width = real.x; lp.height = real.y; }
        } catch (Throwable t) {
            Log.w(tag, "real display size: " + t);
        }
        lp.x = 0;
        lp.y = 0;
        lp.flags |= WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
        return lp;
    }

    static LinearLayout card(Context c) {
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = PanelTheme.px(c, 36);
        card.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(PanelTheme.PANEL_BG);
        bg.setCornerRadius(PanelTheme.px(c, Radius.PANEL_PANEL));
        card.setBackground(bg);
        return card;
    }

    static TextView text(Context c, CharSequence s, float size, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, PanelTheme.pxf(c, size));
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, PanelTheme.px(c, Space.LIST_PAD), 0, PanelTheme.px(c, Space.LIST_PAD));
        return t;
    }
}
