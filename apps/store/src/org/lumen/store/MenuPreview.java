// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.moduleapi.ModuleRows;
import org.lumen.ui.Palette;
import org.lumen.ui.theme.Ui;

/**
 * The projector menu as the module's row will look in it: the page's name, then the row (its glyph, its title and at
 * the end its switch, its value or the chevron of a screen), in the menu's light card. An installed module shows its
 * real row (rows.tsv, its own text); one that is not installed shows the page its category goes to and its name.
 */
final class MenuPreview extends LinearLayout {
    MenuPreview(Context c, Palette p, String head, String note, int icon, String title, ModuleRows.Row row, String value) {
        super(c);
        setOrientation(VERTICAL);
        int pad = Ui.px(c, StoreStyle.MENU_PAD);
        setPaddingRelative(pad, pad, pad, pad);
        setBackground(StoreStyle.round(c, p.panel, StoreStyle.MENU_RADIUS));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);

        LinearLayout h = Widgets.row(c);
        TextView ht = StoreStyle.text(c, StoreStyle.MENU_HEAD, p.text2);
        ht.setText(head);
        ht.setSingleLine(true);
        ht.setEllipsize(TextUtils.TruncateAt.END);
        h.addView(ht, new LayoutParams(0, Widgets.WRAP, 1f));
        if (note != null && !note.isEmpty()) {
            TextView nt = StoreStyle.text(c, StoreStyle.MENU_ROW, p.text3);
            nt.setText(note);
            nt.setSingleLine(true);
            h.addView(nt, Widgets.after(c, Widgets.WRAP, Widgets.WRAP, StoreStyle.MENU_ICON_GAP));
        }
        int hp = Ui.px(c, StoreStyle.MENU_ROW_PAD) / 2;
        h.setPaddingRelative(hp, 0, hp, 0);
        addView(h, new LayoutParams(Widgets.MATCH, Widgets.WRAP));

        LinearLayout r = Widgets.row(c);
        int rp = Ui.px(c, StoreStyle.MENU_ROW_PAD);
        r.setPaddingRelative(rp, 0, rp, 0);
        GradientDrawable bg = StoreStyle.round(c, p.surface2, StoreStyle.MENU_ROW_RADIUS);
        bg.setStroke(Ui.px(c, StoreStyle.MENU_ROW_STROKE), p.panelLine);
        r.setBackground(bg);
        int is = Ui.px(c, StoreStyle.MENU_ICON);
        r.addView(Widgets.icon(c, icon, p.text1), new LayoutParams(is, is));
        TextView t = StoreStyle.text(c, StoreStyle.MENU_HEAD, p.text1);
        t.setText(title);
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        r.addView(t, Widgets.after(c, 0, Widgets.WRAP, StoreStyle.MENU_ICON_GAP));
        ((LayoutParams) t.getLayoutParams()).weight = 1f;
        if (row != null) end(c, p, r, row, value);
        r.setMinimumHeight(Ui.px(c, StoreStyle.MENU_ROW_H));
        addView(r, Widgets.below(c, Widgets.MATCH, Widgets.WRAP, StoreStyle.MENU_HEAD_GAP));
        setContentDescription(head + ", " + title + (value == null || value.isEmpty() ? "" : ", " + value));
    }

    /** What stands at the end of the row {@code r}: the control of its kind, with the value where there is one to say. */
    private static void end(Context c, Palette p, LinearLayout r, ModuleRows.Row row, String value) {
        boolean said = value != null && !value.isEmpty();
        switch (row.kind) {
            case TOGGLE -> end(c, r, new Switch(c, p, row.on(row.byDefault())), Ui.px(c, StoreStyle.SWITCH_W), Ui.px(c, StoreStyle.SWITCH_H));
            case SCREEN -> end(c, r, Widgets.icon(c, R.drawable.lumen_ic_chevron_right, p.text2), Ui.px(c, StoreStyle.MENU_ICON), Ui.px(c, StoreStyle.MENU_ICON));
            case CHOICE -> {
                int n = row.options.size();                    // no labels before the module is installed: its options, the default one filled
                if (said) text(c, p, r, value);
                else end(c, r, new Options(c, p, n, RowPreview.choice(row, null)), Ui.px(c, StoreStyle.OPTION_DOT) * n + Ui.px(c, StoreStyle.OPTION_GAP) * (n - 1),
                        Ui.px(c, StoreStyle.OPTION_DOT));
            }
            case SLIDER -> {
                end(c, r, new Track(c, p, RowPreview.slider(row, value)), Ui.px(c, StoreStyle.TRACK_W), Ui.px(c, StoreStyle.SWITCH_H));
                if (said) text(c, p, r, value);
            }
        }
    }

    private static void text(Context c, Palette p, LinearLayout r, String value) {
        TextView v = StoreStyle.text(c, StoreStyle.MENU_ROW, p.text2);
        v.setText(value);
        v.setSingleLine(true);
        end(c, r, v, Widgets.WRAP, Widgets.WRAP);
    }

    private static void end(Context c, LinearLayout r, View control, int w, int h) { r.addView(control, Widgets.after(c, w, h, StoreStyle.MENU_ICON_GAP)); }

    /** A choice before its labels are known: one dot per option, the default one filled (the menu steps through them). */
    private static final class Options extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Palette pal;
        private final int count, selected;

        Options(Context c, Palette p, int count, int selected) {
            super(c);
            this.pal = p;
            this.count = count;
            this.selected = selected;
        }

        @Override
        protected void onDraw(Canvas cv) {
            float d = getHeight(), gap = Ui.pxf(getContext(), StoreStyle.OPTION_GAP);
            boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
            for (int i = 0; i < count; i++) {
                paint.setColor(i == selected ? pal.text1 : pal.panelLine);
                float x = (rtl ? count - 1 - i : i) * (d + gap);
                cv.drawCircle(x + d / 2f, d / 2f, d / 2f, paint);
            }
        }
    }

    /** A slider at its default: the track filled up to the knob. */
    private static final class Track extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Palette pal;
        private final float at;

        Track(Context c, Palette p, float at) {
            super(c);
            this.pal = p;
            this.at = at;
        }

        @Override
        protected void onDraw(Canvas cv) {
            float k = Ui.pxf(getContext(), StoreStyle.KNOB) / 2f, w = getWidth() - 2 * k, y = getHeight() / 2f;
            float t = Ui.pxf(getContext(), StoreStyle.TRACK_H) / 2f;
            boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
            float knob = rtl ? getWidth() - k - at * w : k + at * w;
            paint.setColor(pal.panelLine);
            cv.drawRoundRect(k, y - t, k + w, y + t, t, t, paint);
            paint.setColor(pal.text1);
            cv.drawRoundRect(Math.min(knob, rtl ? k + w : k), y - t, Math.max(knob, rtl ? k + w : k), y + t, t, t, paint);
            cv.drawCircle(knob, y, k, paint);
        }
    }

    /** The menu's switch at its default (on: the knob at the end, filled track). */
    private static final class Switch extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Palette pal;
        private final boolean on;

        Switch(Context c, Palette p, boolean on) {
            super(c);
            this.pal = p;
            this.on = on;
        }

        @Override
        protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight(), r = h / 2f;
            paint.setColor(on ? pal.text1 : pal.panelLine);
            cv.drawRoundRect(0, 0, w, h, r, r, paint);
            float k = Ui.pxf(getContext(), StoreStyle.KNOB) / 2f, in = r - k;
            boolean end = on != (getLayoutDirection() == LAYOUT_DIRECTION_RTL);
            paint.setColor(on ? pal.surface2 : pal.text3);
            cv.drawCircle(end ? w - in - k : in + k, h / 2f, k, paint);
        }
    }
}
