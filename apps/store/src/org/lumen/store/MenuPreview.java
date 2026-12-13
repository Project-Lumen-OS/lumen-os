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
        if (row != null) {
            View end = null;
            int ew = Widgets.WRAP, eh = Widgets.WRAP;
            if (row.kind == ModuleRows.Kind.TOGGLE) {
                end = new Switch(c, p, row.on(row.byDefault()));
                ew = Ui.px(c, StoreStyle.SWITCH_W);
                eh = Ui.px(c, StoreStyle.SWITCH_H);
            } else if (row.kind == ModuleRows.Kind.SCREEN) {
                end = Widgets.icon(c, R.drawable.lumen_ic_chevron_right, p.text2);
                ew = eh = Ui.px(c, StoreStyle.MENU_ICON);
            } else if (row.kind == ModuleRows.Kind.CHOICE && (value == null || value.isEmpty())) {
                // no labels before the module is installed: its options, the default one filled
                end = new Options(c, p, row.options.size(), RowPreview.choice(row, null));
                ew = Ui.px(c, StoreStyle.OPTION_DOT) * row.options.size()
                        + Ui.px(c, StoreStyle.OPTION_GAP) * (row.options.size() - 1);
                eh = Ui.px(c, StoreStyle.OPTION_DOT);
            } else if (row.kind == ModuleRows.Kind.SLIDER) {
                r.addView(new Track(c, p, RowPreview.slider(row, value)),
                        Widgets.after(c, Ui.px(c, StoreStyle.TRACK_W), Ui.px(c, StoreStyle.SWITCH_H), StoreStyle.MENU_ICON_GAP));
            }
            if (end == null && value != null && !value.isEmpty()) {
                TextView v = StoreStyle.text(c, StoreStyle.MENU_ROW, p.text2);
                v.setText(value);
                v.setSingleLine(true);
                end = v;
            }
            if (end != null) r.addView(end, Widgets.after(c, ew, eh, StoreStyle.MENU_ICON_GAP));
        }
        r.setMinimumHeight(Ui.px(c, StoreStyle.MENU_ROW_H));
        addView(r, Widgets.below(c, Widgets.MATCH, Widgets.WRAP, StoreStyle.MENU_HEAD_GAP));
        setContentDescription(head + ", " + title + (value == null || value.isEmpty() ? "" : ", " + value));
    }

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
