// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import org.lumen.ui.LumenTheme;
import org.lumen.ui.page.PillButton;
import org.lumen.ui.theme.Theme.Radius;
import org.lumen.ui.theme.Theme.Size;
import org.lumen.ui.theme.Theme.Space;
import org.lumen.ui.theme.ThemeDimen;
import org.lumen.ui.theme.Ui;

import java.util.Arrays;

/**
 * What a screen of the installer is drawn of: one scrolling column with a title, text, cards, switches and a row of buttons. It knows
 * no step of the install; {@link InstallActivity} says what stands on it.
 */
final class InstallPage {
    private final Activity a;
    private final LinearLayout col;
    /** the button of the folded details, until the row of buttons takes it */
    private PillButton detailsButton;

    InstallPage(Activity a) {
        this.a = a;
        ScrollView sv = new ScrollView(a);
        sv.setFillViewport(true);
        sv.setDefaultFocusHighlightEnabled(false);   // a screen without buttons (progress) focuses the scroller itself
        col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setClipChildren(false);
        col.setClipToPadding(false);
        col.setPadding(dp(Space.PAGE_PAD_H_LIVE), dp(Space.PAGE_PAD_V_LIVE_COL_A), dp(Space.PAGE_PAD_H_LIVE), dp(Space.PAGE_PAD_V_LIVE_COL));
        sv.addView(col);
        sv.setBackgroundColor(Look.BG);
        a.setContentView(sv);
    }

    void clear() { col.removeAllViews(); }

    void add(View v, LinearLayout.LayoutParams lp) { col.addView(v, lp); }

    /** The header: the screen title and, at its end, the round "i" for About ({@code about}). */
    void title(int res, boolean about) {
        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setClipChildren(false);
        TextView t = Look.text(a, a.getString(res), Look.TITLE, Look.TEXT);
        head.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (about) {
            TextView i = Look.infoButton(a);
            i.setContentDescription(a.getString(R.string.about_title));
            i.setOnClickListener(v -> a.startActivity(new Intent(a, AboutActivity.class)));
            head.addView(i, new LinearLayout.LayoutParams(dp(Size.PAGE_ICON), dp(Size.PAGE_ICON)));
        }
        col.addView(head, full(0, 0, 0, dp(Space.ROW_GAP_LIVE_TITLE)));
    }

    void body(String s) {
        if (s == null || s.isEmpty()) return;
        col.addView(Look.text(a, s, Look.BODY, Look.TEXT), full(0, 0, 0, dp(Space.TEXT_GAP_LIVE_BODY)));
    }

    /**
     * A switch: a card row with its yes / no at the end, OK runs {@code flip} (null: it only shows, and takes no focus). DOWN from the wide
     * row lands on the view {@code down}, never on the button beside it.
     */
    void toggle(String tag, int title, int sub, boolean on, int above, int down, Runnable flip) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPaddingRelative(dp(Space.ROW_PAD_H_LIVE_ROW), dp(Space.ROW_PAD_V_LIVE), dp(Space.ROW_PAD_H_LIVE_GOOGLE_ROW), dp(Space.ROW_PAD_V_LIVE));
        LinearLayout txt = new LinearLayout(a);
        txt.setOrientation(LinearLayout.VERTICAL);
        txt.addView(Look.text(a, a.getString(title), Look.CARD_TITLE, Look.TEXT));
        txt.addView(Look.text(a, a.getString(sub), Look.SUB, Look.DIM), margins(0, dp(Space.TEXT_GAP_LIVE_GOOGLE_ROW), 0, 0));
        row.addView(txt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(Look.pill(a, a.getString(on ? R.string.google_yes : R.string.google_no), on), margins(dp(Space.ITEM_GAP_LIVE_BUTTONS), 0, 0, 0));
        if (flip == null) row.setBackground(Look.round(Look.CARD, dp(Radius.CARD_LIVE_FOCUS_ROW), 0, 0));
        else {
            Look.focusRow(row);
            row.setOnClickListener(v -> {
                flip.run();
                col.post(() -> { View r = col.findViewWithTag(tag); if (r != null) r.requestFocus(); });
            });
            row.setTag(tag);
            row.setNextFocusDownId(down);
        }
        col.addView(row, full(0, above, 0, dp(Space.ROW_GAP_LIVE_GOOGLE_ROW)));
    }

    /** The plain details of a screen, folded away behind "Details" (never engine text: the saved report has that). */
    void details(CharSequence s) {
        if (s == null || s.toString().trim().isEmpty()) return;
        TextView d = Look.text(a, s, Look.NOTE, Look.DIM);
        d.setVisibility(View.GONE);
        d.setPadding(dp(Space.CARD_PAD_H_LIVE_DETAILS), dp(Space.CARD_PAD_V), dp(Space.CARD_PAD_H_LIVE_DETAILS), dp(Space.CARD_PAD_V));
        d.setBackground(Look.round(Look.CARD, dp(Radius.CARD_LIVE_DETAILS), 0, 0));
        PillButton b = button(R.string.btn_details, false, null);
        b.setOnClickListener(v -> {
            boolean show = d.getVisibility() != View.VISIBLE;
            d.setVisibility(show ? View.VISIBLE : View.GONE);
            b.setText(show ? R.string.btn_hide_details : R.string.btn_details);
        });
        b.setTag("details");
        col.addView(d, full(0, dp(Space.SECTION_GAP), 0, dp(Space.SECTION_GAP)));
        detailsButton = b;
    }

    /** A bar of 0 to 1000 with its line under it. */
    ProgressBar progress(int below) {
        ProgressBar p = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        p.setMax(1000);
        p.setProgressTintList(ColorStateList.valueOf(Look.ACC));
        p.setProgressBackgroundTintList(ColorStateList.valueOf(Look.CARD2));
        col.addView(p, full(0, dp(Space.SECTION_GAP_LIVE_DOWNLOAD_TOP), 0, below));
        return p;
    }

    /** A button of the row under a screen; {@code focus}: the one that the screen starts on. */
    PillButton button(int res, boolean focus, View.OnClickListener l) {
        PillButton b = new PillButton(a, LumenTheme.DARK, a.getText(res), focus ? PillButton.Role.PRIMARY : PillButton.Role.SECONDARY, PillButton.PAGE);
        b.setMinWidth(dp(Size.PAGE_BUTTON_MIN_W));
        b.setOnClickListener(l);
        return b;
    }

    void buttons(PillButton... bs) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClipChildren(false);
        row.setPadding(dp(Space.LIST_PAD), dp(Space.LIST_PAD), dp(Space.LIST_PAD), dp(Space.LIST_PAD));   // room for the focused button's scale
        for (PillButton b : bs) row.addView(b, margins(0, 0, dp(Space.ITEM_GAP_LIVE_BUTTONS), 0));
        if (detailsButton != null) { row.addView(detailsButton, margins(0, 0, dp(Space.ITEM_GAP_LIVE_BUTTONS), 0)); detailsButton = null; }
        col.addView(row, margins(0, dp(Space.ROW_GAP), 0, 0));
        View first = PillButton.first(Arrays.asList(bs));
        if (first != null) first.post(first::requestFocus);
    }

    /** A theme size (design px) in real px. */
    int dp(@ThemeDimen float design) { return Ui.px(a, design); }

    /** {@code start} and {@code end} in the reading direction. */
    LinearLayout.LayoutParams margins(int start, int t, int end, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.setMargins(0, t, 0, b);
        p.setMarginStart(start);
        p.setMarginEnd(end);
        return p;
    }

    LinearLayout.LayoutParams full(int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.setMargins(l, t, r, b);
        return p;
    }
}
