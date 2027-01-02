// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.privacy.LumenServers;
import org.lumen.projector.R;
import org.lumen.projector.ui.ToolActivity;
import org.lumen.qr.QrView;
import org.lumen.ui.LumenTheme;
import org.lumen.ui.Palette;
import org.lumen.ui.page.PillButton;
import org.lumen.ui.theme.TextStyle;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

/**
 * The card of the row "Support the project": a few words and the address of the project for the camera of a phone. The ways to pay stand on that
 * page and not here, so they can change without a new Lumen OS. Nothing opens this card but the press of its row, and the projector itself asks
 * nobody anything for it. A tool screen (KeyTools): the menu steps aside while it is in front and is back on its row after BACK or Close.
 */
public final class SupportActivity extends ToolActivity {
    private static final String TAG = "LumenSupport", SITE = "lumen-os.net", PAGE = "#donate";
    private static final int WIDTH = 1300, CODE = 380;
    private Palette pal;

    static boolean open(Context c) {
        try {
            c.startActivity(new Intent(c, SupportActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return true;
        } catch (RuntimeException e) {
            Log.w(TAG, "open: " + e);
            return false;
        }
    }

    /** What the code says. */
    static String address(String language) { return LumenServers.site(language, PAGE); }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        pal = LumenTheme.palette(this);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Palette.alpha(pal.scrim, Theme.Alpha.SCRIM));
        root.addView(card(), new FrameLayout.LayoutParams(px(WIDTH), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        setContentView(root);
    }

    private int px(float design) { return Ui.px(this, design); }

    private View card() {
        LinearLayout card = new LinearLayout(this);
        card.setClipChildren(false);
        card.setClipToPadding(false);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(pal.panel);
        bg.setCornerRadius(px(Theme.Radius.PANEL));
        card.setBackground(bg);
        int side = px(Theme.Space.CARD_PAD_H_WALL_INTRO), top = px(Theme.Space.CARD_PAD_H_WALL_INTRO);
        card.setPadding(side, top, side, top);
        card.addView(words(), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        LinearLayout.LayoutParams code = new LinearLayout.LayoutParams(px(CODE), ViewGroup.LayoutParams.WRAP_CONTENT);
        code.setMarginStart(side);
        card.addView(code(), code);
        return card;
    }

    private View words() {
        LinearLayout l = column(Gravity.START);
        line(l, Theme.Text.TITLE, pal.ptext1, R.string.lumen_m_support, 0);
        line(l, Theme.Text.BODY, pal.ptext2, R.string.lumen_support_free, Theme.Space.TITLE_GAP);
        line(l, Theme.Text.BODY, pal.ptext2, R.string.lumen_support_coffee, Theme.Space.TEXT_GAP);
        line(l, Theme.Text.CAPTION, pal.ptext3, R.string.lumen_support_same, Theme.Space.TEXT_GAP);
        l.addView(new View(this), new LinearLayout.LayoutParams(0, 0, 1f));
        PillButton close = new PillButton(this, pal, getText(R.string.lumen_close), PillButton.Role.PRIMARY);
        close.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        at.topMargin = px(Theme.Space.TITLE_GAP);
        l.addView(close, at);
        close.requestFocus();
        return l;
    }

    private View code() {
        LinearLayout l = column(Gravity.CENTER_HORIZONTAL);
        String language = getResources().getConfiguration().getLocales().get(0).getLanguage();
        l.addView(new QrView(this, address(language)).corner(Ui.pxf(this, Theme.Radius.CARD)), new LinearLayout.LayoutParams(px(CODE), px(CODE)));
        TextView site = line(l, Theme.Text.BODY, pal.ptext1, 0, Theme.Space.TEXT_GAP);
        site.setText(SITE);
        line(l, Theme.Text.CAPTION, pal.ptext3, R.string.lumen_support_ways, 0);
        return l;
    }

    private LinearLayout column(int gravity) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(gravity);
        l.setClipChildren(false);
        return l;
    }

    private TextView line(LinearLayout to, TextStyle style, int color, int text, float gap) {
        TextView t = new TextView(this);
        Ui.textSp(t, style, color);
        if (text != 0) t.setText(text);
        t.setGravity(to.getGravity());
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        l.topMargin = px(gap);
        to.addView(t, l);
        return t;
    }

    /** The gear changes nothing on this card. */
    @Override
    public void onMenuKey(boolean held) {}
}
