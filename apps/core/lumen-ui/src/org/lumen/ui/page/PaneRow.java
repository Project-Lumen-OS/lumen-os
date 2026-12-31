// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui.page;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Locale;

import org.lumen.ui.Palette;
import org.lumen.ui.theme.Curves;
import org.lumen.ui.theme.TextStyle;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

/**
 * One row of a page: an icon, a title, a second line, and at the end a switch or a mark (the stock Android TV row: a switch
 * for an on/off setting, a chevron for a row that opens a page). Focused it is the filled pill of the palette ({@link
 * Palette#focus} under {@link Palette#onFocus}), a little larger and lifted. OK clicks it.
 */
public final class PaneRow extends LinearLayout {
    /** Where a row stands: one of a few on a {@link TwoPane}, one of a list, or a fact with its value beside it. */
    public enum Kind {
        PAGE(PaneStyle.ROW_H, PaneStyle.ROW_ICON, PaneStyle.CHEVRON, PaneStyle.ROW_FOCUS_SCALE),
        LIST(Theme.Size.LIST_ROW_H, 32, 32, Theme.Focus.ROW),
        FACT(Theme.Size.LIST_ROW_H_SHORT, 30, 30, Theme.Focus.ROW);

        final int height, icon, mark;
        final float grow;

        Kind(int height, int icon, int mark, float grow) {
            this.height = height;
            this.icon = icon;
            this.mark = mark;
            this.grow = grow;
        }
    }

    /** The column with the names of the facts. */
    private static final int FACT_W = 280;

    private final Palette pal;
    private final Kind kind;
    private final ImageView icon;
    private final TextView title, sub;
    private ImageView mark;
    private Toggle toggle;
    private final GradientDrawable fill = new GradientDrawable();

    public PaneRow(Context c, Palette p, Kind k, Drawable ic, CharSequence label, CharSequence second) {
        super(c);
        pal = p;
        kind = k;
        boolean fact = k == Kind.FACT;
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setMinimumHeight(Ui.px(c, k.height));
        int pad = Ui.px(c, PaneStyle.ROW_PAD);
        setPaddingRelative(pad, 0, pad, 0);
        setFocusable(true);
        setClickable(true);
        setDefaultFocusHighlightEnabled(false);
        final int radius = Ui.px(c, PaneStyle.ROW_RADIUS);
        fill.setCornerRadius(radius);
        fill.setColor(0);
        setBackground(fill);
        setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View v, android.graphics.Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius);
            }
        });
        setClipToOutline(true);
        setOutlineAmbientShadowColor(p.shadow);
        setOutlineSpotShadowColor(p.shadow);

        icon = new ImageView(c);
        LayoutParams ilp = new LayoutParams(Ui.px(c, k.icon), Ui.px(c, k.icon));
        ilp.setMarginEnd(Ui.px(c, PaneStyle.ROW_ICON_GAP));
        addView(icon, ilp);
        setIcon(ic);

        title = words(k == Kind.PAGE ? PaneStyle.ROW_TITLE : fact ? Theme.Text.CAPTION : Theme.Text.LABEL);
        title.setText(label);
        sub = words(fact ? Theme.Text.VALUE : PaneStyle.ROW_SUB);
        if (k != Kind.PAGE) {
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            secondLines(fact ? 1 : 2);
        }
        if (fact) {
            addView(title, new LayoutParams(Ui.px(c, FACT_W), ViewGroup.LayoutParams.WRAP_CONTENT));
            LayoutParams v = new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            v.setMarginStart(Ui.px(c, PaneStyle.ROW_ICON_GAP));
            addView(sub, v);
        } else {
            LinearLayout texts = new LinearLayout(c);
            texts.setOrientation(VERTICAL);
            texts.addView(title);
            LayoutParams slp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = Ui.px(c, PaneStyle.ROW_SUB_GAP);
            texts.addView(sub, slp);
            LayoutParams tlp = new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tlp.topMargin = tlp.bottomMargin = Ui.px(c, k == Kind.PAGE ? Theme.Space.ROW_GAP_PANE_BOTTOM : Theme.Space.SECTION_GAP);
            addView(texts, tlp);
        }
        setSecond(second);
        paint(false);
    }

    /** The open digits of {@link PaneStyle#FEATURES} belong to the two-pane pages, a list has the letters of its page. */
    private TextView words(TextStyle s) {
        TextView t = PaneStyle.text(getContext(), s, pal.text1, 0);
        if (kind != Kind.PAGE) t.setFontFeatureSettings(null);
        t.setTextAlignment(TEXT_ALIGNMENT_VIEW_START);
        return t;
    }

    /** The icon at the start; null leaves no room for one. */
    public void setIcon(Drawable d) {
        icon.setImageDrawable(d == null ? null : d.mutate());
        icon.setVisibility(d == null ? GONE : VISIBLE);
    }

    /** A switch at the end (an on/off setting); {@link #setOn} moves it. */
    public PaneRow withSwitch(boolean on) {
        Context c = getContext();
        toggle = new Toggle(c);
        toggle.on = on;
        LayoutParams lp = new LayoutParams(Ui.px(c, PaneStyle.SWITCH_W), Ui.px(c, PaneStyle.SWITCH_H));
        lp.setMarginStart(Ui.px(c, PaneStyle.ROW_ICON_GAP));
        addView(toggle, lp);
        return this;
    }

    /**
     * A mark at the end: a chevron on a row that opens a page (an auto-mirrored drawable points along the reading
     * direction), the radio button of a choice, a check. Another one takes its place.
     */
    public PaneRow withMark(Drawable d) {
        if (mark == null) {
            Context c = getContext();
            mark = new ImageView(c);
            LayoutParams lp = new LayoutParams(Ui.px(c, kind.mark), Ui.px(c, kind.mark));
            lp.setMarginStart(Ui.px(c, PaneStyle.ROW_ICON_GAP));
            addView(mark, lp);
        }
        mark.setImageDrawable(d.mutate());
        paint(isFocused());
        return this;
    }

    /** The language of the title, for the shapes of its letters (a Chinese name in a Japanese list). */
    public PaneRow titleIn(Locale l) {
        title.setTextLocale(l);
        return this;
    }

    /** No more than {@code n} lines under the title. */
    public PaneRow secondLines(int n) {
        sub.setMaxLines(n);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        return this;
    }

    public boolean isOn() {
        return toggle != null && toggle.on;
    }

    public void setOn(boolean on) {
        if (toggle == null || toggle.on == on) return;
        toggle.on = on;
        toggle.invalidate();
        sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_CLICKED);
    }

    /** The second line, or the value of a fact; without words it takes no room. */
    public void setSecond(CharSequence text) {
        if (!TextUtils.equals(sub.getText(), text)) sub.setText(text);
        sub.setVisibility(TextUtils.isEmpty(text) ? GONE : VISIBLE);
    }

    public CharSequence title() {
        return title.getText();
    }

    @Override
    protected void onFocusChanged(boolean focused, int direction, android.graphics.Rect previous) {
        super.onFocusChanged(focused, direction, previous);
        paint(focused);
        float s = focused ? kind.grow : 1f;
        boolean still = Ui.reducedMotion(getContext());
        animate().scaleX(s).scaleY(s).translationZ(0)
                .setDuration(still ? 0 : focused ? Theme.Motion.FOCUS_IN : Theme.Motion.FOCUS_OUT)
                .setInterpolator(Curves.STANDARD).start();
        setElevation(focused ? Ui.px(getContext(), PaneStyle.ROW_ELEVATION) : 0);
    }

    private void paint(boolean focused) {
        int ink = focused ? pal.onFocus : pal.text1;
        fill.setColor(focused ? pal.focus : 0);
        int quiet = focused ? Palette.alpha(pal.onFocus, PaneStyle.SUB_ON_FOCUS) : pal.text3;
        title.setTextColor(kind == Kind.FACT ? quiet : ink);
        sub.setTextColor(kind == Kind.FACT ? ink : quiet);
        icon.setColorFilter(ink);
        if (mark != null) mark.setColorFilter(ink);
        if (toggle != null) toggle.invalidate();
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        if (toggle != null) {
            info.setClassName("android.widget.Switch");
            info.setCheckable(true);
            info.setChecked(toggle.on);
        }
    }

    /** The switch: track and knob in the row's colours, on = the knob at the end. */
    private final class Toggle extends View {
        boolean on;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Toggle(Context c) {
            super(c);
            setFocusable(false);
            setClickable(false);
        }

        @Override
        protected void onDraw(Canvas cv) {
            boolean f = PaneRow.this.isFocused();
            int track, knob;
            if (on) {
                track = f ? pal.onFocus : pal.text1;
                knob = f ? pal.focus : pal.onFocus;
            } else {
                track = f ? Palette.alpha(pal.onFocus, Theme.Alpha.TRACK_PANE_TRACK) : pal.panelLine;
                knob = f ? Palette.alpha(pal.onFocus, Theme.Alpha.TRACK_PANE_KNOB) : pal.text3;
            }
            float w = getWidth(), h = getHeight(), r = h / 2f;
            paint.setColor(track);
            cv.drawRoundRect(0, 0, w, h, r, r, paint);
            float k = Ui.px(getContext(), PaneStyle.KNOB) / 2f, in = Ui.px(getContext(), PaneStyle.KNOB_INSET);
            boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
            boolean end = on != rtl;
            float cx = end ? w - in - k : in + k;
            paint.setColor(knob);
            cv.drawCircle(cx, h / 2f, k, paint);
        }
    }
}
