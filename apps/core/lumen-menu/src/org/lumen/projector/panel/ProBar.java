// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.TextPaint;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;

import org.lumen.menu.ProKeyRule;
import org.lumen.projector.ui.ChoiceRow;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.projector.ui.PageAccess;
import org.lumen.projector.ui.Panel;
import org.lumen.projector.ui.PanelHost;
import org.lumen.projector.ui.Row;
import org.lumen.projector.ui.SliderRow;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

/**
 * The small bar of a remote key given a professional setting (ProKeys): the setting's name, its value and a thin track,
 * low on the picture, nothing else (2026-11-30: "минимальный, чтоб прям не отвлекало"). LEFT / RIGHT change the
 * setting through its own menu row (the menu's setters, locks and notes, as the menu's picture adjustment strip,
 * AdjustMode), the bar goes 3 s after the last key; BACK, OK, UP and DOWN close it, and the keys belong to the film
 * again (ProKeyRule). Its window takes the keys only while it shows (the menu's host: an overlay on Z9X, HB, Play 6, the
 * menu activity on the X50 family). Two looks for the choice ({@link Look}): the thin bar at the bottom centre
 * (default) and the compact pill at the bottom start; the one he does not pick goes.
 */
final class ProBar extends Panel {
    /** The look shown (choice pending: the other look is removed once he picks). */
    static volatile Look look = Look.BAR;

    /** The two looks, design px at 1920 x 1080. */
    enum Look {
        /** A thin bar at the bottom centre: the name and the value on one line, the track under them. */
        BAR(680, 76, 64, false),
        /** A compact pill at the bottom start: a small ring of the value, the name, the value. */
        PILL(440, 60, 56, true);

        final int w, h, bottom;
        final boolean start;

        Look(int w, int h, int bottom, boolean start) {
            this.w = w;
            this.h = h;
            this.bottom = bottom;
            this.start = start;
        }
    }

    final String key;
    private final Row row;
    /** The host it shows on: closes it (Panel.dismiss reaches only an OverlayHost, not the X50 menu activity). */
    private final PanelHost host;
    private final Look shown = look;
    private BarView view;
    private long okDown = -1;

    ProBar(String key, Row row, PanelHost host) {
        this.key = key;
        this.row = row;
        this.host = host;
    }

    /** Closes the bar with its fade, on either host. */
    void close() {
        if (isShowing()) host.dismiss(this);
    }

    @Override
    protected View onCreateView(Context c) {
        view = new BarView(c, shown);
        // one drawn view with no focusable child: a host that hands keys down the focus chain (ActivityPanelHost, the
        // X50 family's menu activity) gives a key only to a focused view, so the bar takes the focus (as GmController)
        view.setFocusableInTouchMode(true);
        view.setDefaultFocusHighlightEnabled(false);
        view.setSoundEffectsEnabled(false);
        sync();
        return view;
    }

    @Override
    protected WindowManager.LayoutParams onCreateLayoutParams(Context c) {
        // the pill at the reading start: left, right in a right to left language (both hosts put x on that side)
        int side = MenuStyle.rtl(c) ? Gravity.RIGHT : Gravity.LEFT;
        int gravity = Gravity.BOTTOM | (shown.start ? side : Gravity.CENTER_HORIZONTAL);
        WindowManager.LayoutParams lp = OverlayHost.params(Ui.px(c, shown.w), Ui.px(c, shown.h), gravity);
        lp.y = Ui.px(c, shown.bottom);
        lp.x = shown.start ? Ui.px(c, MenuLayout.MARGIN) : 0;            // the menu's own screen margin
        return lp;
    }

    @Override
    protected long autoHideMs() { return ProKeyRule.HIDE_MS; }

    /** LEFT / RIGHT step the row (mirrored in a right to left language, as the menu's rows); OK, UP, DOWN close. */
    @Override
    protected boolean onKeyEvent(KeyEvent ev) {
        int k = ev.getKeyCode();
        boolean down = ev.getAction() == KeyEvent.ACTION_DOWN;
        int dir = ProKeyRule.step(k, view != null && view.rtl);
        if (dir != 0) {
            if (down) {
                PageAccess.step(row, dir, ev.getRepeatCount());
                sync();
            }
            return true;
        }
        if (ProKeyRule.closes(k)) {
            if (down) {
                if (ev.getRepeatCount() == 0) okDown = ev.getDownTime();
            } else {
                boolean ours = okDown == ev.getDownTime() && !ev.isCanceled();   // a lone UP (the key's DOWN went elsewhere): nothing
                okDown = -1;
                if (ours) close();
            }
            return true;
        }
        return false;
    }

    /** A calm fade in, no slide. */
    @Override
    protected void onShown(View root) {
        if (view != null) view.requestFocus();
        root.setAlpha(0f);
        root.animate().alpha(1f).setDuration(Theme.Motion.MS200).start();
    }

    @Override
    protected void animateOut(View root, Runnable end) {
        root.animate().cancel();
        root.animate().alpha(0f).setDuration(Theme.Motion.MS200).withEndAction(end).start();
    }

    /** Redraws from the row; a row that closed (hidden or greyed by a new read) takes the bar away. */
    void sync() {
        if (row.getVisibility() != View.VISIBLE || !row.isRowEnabled()) {
            close();
            return;
        }
        if (view != null) view.show(row);
    }

    /** What the bar shows now (the walk and the tests): name = value. */
    String shownText() { return view == null ? null : view.title + " = " + view.value; }

    Look look() { return shown; }

    /** The drawing: one row as the look shows it. */
    static final class BarView extends View {
        private final Look look;
        final boolean rtl;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();
        private final TextPaint name, val;
        String title = "", value = "";
        /** The value 0..1 along the track; a choice's step and count, else count 0. */
        private float at, from;
        private int step, steps;

        BarView(Context c, Look look) {
            super(c);
            this.look = look;
            rtl = MenuStyle.rtl(c);
            boolean bar = look == Look.BAR;
            name = MenuStyle.text(c, bar ? Theme.Text.MENU_LABEL : Theme.Text.MENU_CAPTION, bar ? MenuStyle.INK : MenuStyle.MUTE);
            val = MenuStyle.text(c, bar ? Theme.Text.MENU_LABEL : Theme.Text.MENU_BUTTON, bar ? MenuStyle.ACCENT : MenuStyle.INK);
            setLayoutDirection(rtl ? LAYOUT_DIRECTION_RTL : LAYOUT_DIRECTION_LTR);
        }

        void show(Row r) {
            title = r.getTitle() == null ? "" : r.getTitle().toString();
            steps = 0;
            if (r instanceof SliderRow) {
                SliderRow s = (SliderRow) r;
                value = s.valueText().toString();
                float[] span = MenuLayout.fillSpan(s.isKnown() ? s.getValue() : null, s.getMin(), s.getMax());
                from = span[0];
                at = span[1];
            } else {
                ChoiceRow c = (ChoiceRow) r;
                CharSequence t = PageAccess.choiceLabel(c);
                value = t == null ? "\u2026" : t.toString();
                steps = Math.max(1, PageAccess.choiceCount(c));
                step = c.getSelected();
                from = 0f;
                at = steps < 2 || step < 0 ? 0f : step / (float) (steps - 1);
            }
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float k = getWidth() / (float) look.w, w = getWidth(), h = getHeight();
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(MenuStyle.PANEL);
            box.set(0, 0, w, h);
            float radius = look == Look.PILL ? h / 2f : Theme.Radius.MENU_ROW * k;
            c.drawRoundRect(box, radius, radius, fill);
            if (look == Look.BAR) drawBar(c, k, w);
            else drawPill(c, k, w, h);
        }

        /** Name at the start, value at the end, the track under both. */
        private void drawBar(Canvas c, float k, float w) {
            float pad = 28 * k, base = 31 * k - (name.ascent() + name.descent()) / 2f;
            float vw = val.measureText(value);
            text(c, value, w - pad - vw, vw, base, val, w);
            String t = fit(title, name, w - 2 * pad - vw - 24 * k);
            text(c, t, pad, name.measureText(t), base, name, w);
            track(c, pad, w - pad, 54 * k, 4 * k, 7 * k, w);
        }

        /** A small ring of the value, then the name, the value at the end. */
        private void drawPill(Canvas c, float k, float w, float h) {
            float pad = 22 * k, ring = 13 * k, cx = pad + ring, cy = h / 2f;
            fill.setStyle(Paint.Style.STROKE);
            fill.setStrokeWidth(Theme.Stroke.W4 * k);
            fill.setStrokeCap(Paint.Cap.ROUND);
            fill.setColor(MenuStyle.TRACK);
            float rx = rtl ? w - cx : cx;
            box.set(rx - ring, cy - ring, rx + ring, cy + ring);
            c.drawOval(box, fill);
            fill.setColor(MenuStyle.ACCENT);
            float sweep = 360f * Math.max(0.02f, at - from);
            c.drawArc(box, -90f + 360f * from * (rtl ? -1 : 1), rtl ? -sweep : sweep, false, fill);
            fill.setStyle(Paint.Style.FILL);
            float x0 = pad + 2 * ring + 16 * k;
            float vw = val.measureText(value);
            float vbase = cy - (val.ascent() + val.descent()) / 2f, nbase = cy - (name.ascent() + name.descent()) / 2f;
            text(c, value, w - pad - vw, vw, vbase, val, w);
            String t = fit(title, name, w - x0 - pad - vw - 22 * k);
            text(c, t, x0, name.measureText(t), nbase, name, w);
        }

        /** A thin track from l to r (left to right coordinates, mirrored in RTL): a slider's fill, a choice's steps. */
        private void track(Canvas c, float l, float r, float y, float th, float knob, float w) {
            fill.setColor(MenuStyle.TRACK);
            if (steps >= 2) {
                float gap = 6 * k(w), seg = (r - l - gap * (steps - 1)) / steps;
                for (int i = 0; i < steps; i++) {
                    float x = l + i * (seg + gap);
                    fill.setColor(i == step ? MenuStyle.ACCENT : MenuStyle.TRACK);
                    rect(c, x, x + seg, y, th, w);
                }
                return;
            }
            rect(c, l, r, y, th, w);
            fill.setColor(MenuStyle.ACCENT);
            float a = l + (r - l) * from, b = l + (r - l) * at;
            if (b > a) rect(c, a, b, y, th, w);
            float kx = l + (r - l) * (from > 0f && at == from ? from : at);
            c.drawCircle(rtl ? w - kx : kx, y, knob, fill);
        }

        private float k(float w) { return w / look.w; }

        private void rect(Canvas c, float a, float b, float y, float th, float w) {
            if (rtl) { float t = w - b; b = w - a; a = t; }
            box.set(a, y - th / 2f, b, y + th / 2f);
            c.drawRoundRect(box, th / 2f, th / 2f, fill);
        }

        /** Text at left to right x, mirrored to the other side in a right to left language. */
        private void text(Canvas c, String s, float x, float width, float base, TextPaint p, float w) {
            c.drawText(s, rtl ? w - x - width : x, base, p);
        }

        /** {@code s} cut with an ellipsis to {@code room} px. */
        private static String fit(String s, TextPaint p, float room) {
            if (p.measureText(s) <= room) return s;
            String e = "\u2026";
            int n = s.length();
            while (n > 0 && p.measureText(s.substring(0, n) + e) > room) n--;
            return s.substring(0, n) + e;
        }
    }
}
