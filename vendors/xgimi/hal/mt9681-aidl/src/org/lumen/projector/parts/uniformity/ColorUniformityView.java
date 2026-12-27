// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.uniformity;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import org.lumen.projector.R;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

/**
 * The colour uniformity editor's screen (ColorUniformityActivity): the stock grid (white cells, #C0C0C0 lines, black
 * corner marks and cross), the parameter panel and the dialogs, drawn from the editor and the activity's state.
 */
final class ColorUniformityView extends View {
    /** What is on screen. HINT, ASK_SWITCH and ASK_EXIT are questions with two buttons. */
    enum Shown { LOADING, HINT, GRID, PANEL, ASK_SWITCH, ASK_EXIT }

    static final int ROW_MODE = 0, ROW_RESET = 4, ROWS = 5;
    private final ColorUniformityEditor editor;
    Shown shown = Shown.LOADING;
    /** The focused row of the panel and the focused button of a question (0 the first). */
    int panelRow, button;
    private final Paint white = new Paint(), grid = new Paint(), mark = new Paint(), panel = new Paint(Paint.ANTI_ALIAS_FLAG),
            focus = new Paint(Paint.ANTI_ALIAS_FLAG), bar = new Paint(Paint.ANTI_ALIAS_FLAG),
            text = new Paint(Paint.ANTI_ALIAS_FLAG), dim = new Paint(Paint.ANTI_ALIAS_FLAG),
            arrow = new Paint(Paint.ANTI_ALIAS_FLAG);

    ColorUniformityView(Context c, ColorUniformityEditor editor) {
        super(c);
        this.editor = editor;
        white.setColor(Theme.Color.WHITE); // theme: the stock uniformity test pattern
        grid.setColor(Color.parseColor("#C0C0C0")); // theme: the stock uniformity test pattern
        grid.setStyle(Paint.Style.STROKE);
        grid.setStrokeWidth(1f);
        mark.setColor(Theme.Color.BLACK); // theme: the stock uniformity test pattern
        mark.setStrokeWidth(4f); // theme: the stock uniformity test pattern
        panel.setColor(Theme.Color.SHEET_1X);
        focus.setColor(Theme.Color.LUMEN_BLUE);
        bar.setColor(Theme.Color.WHITE_TRACK);
        text.setColor(Theme.Color.WHITE);
        Ui.style(c, text, Theme.Text.BODY);
        dim.set(text);
        dim.setColor(Theme.Color.WHITE_MUTED);
        arrow.setColor(Theme.Color.WHITE);
        arrow.setStrokeCap(Paint.Cap.ROUND);
    }

    @Override protected void onDraw(Canvas c) {
        if (shown == Shown.LOADING) return;
        if (shown != Shown.HINT) c.drawRect(0, 0, getWidth(), getHeight(), white);     // the note: over the menu
        if (shown != Shown.HINT) drawGrid(c);
        if (shown == Shown.PANEL || shown == Shown.ASK_SWITCH) drawPanel(c);
        if (shown == Shown.HINT) dialog(c, getContext().getString(R.string.cu_enter_title), getContext().getString(R.string.cu_enter_desc),
                getContext().getString(R.string.cu_later), getContext().getString(R.string.cu_restore));
        if (shown == Shown.ASK_SWITCH) dialog(c, null, getContext().getString(R.string.cu_switch), getContext().getString(R.string.lumen_m_custom_confirm),
                getContext().getString(R.string.lumen_m_cancel));
        if (shown == Shown.ASK_EXIT) dialog(c, null, getContext().getString(R.string.cu_exit), getContext().getString(R.string.lumen_m_custom_confirm),
                getContext().getString(R.string.lumen_m_cancel));
    }

    private void drawGrid(Canvas c) {
        int cols = ColorUniformity.cols(editor.mode), rows = ColorUniformity.rows(editor.mode);
        float w = getWidth() / (float) cols, h = getHeight() / (float) rows;
        for (int r = 0; r < rows; r++) for (int k = 0; k < cols; k++) c.drawRect(k * w, r * h, (k + 1) * w, (r + 1) * h, grid);
        float l = editor.col * w, t = editor.row * h, rr = l + w, b = t + h, m = 16f, x = l + w / 2f, y = t + h / 2f;
        c.drawLine(l, t, l + m, t, mark);
        c.drawLine(l, t, l, t + m, mark);
        c.drawLine(rr - m, t, rr, t, mark);
        c.drawLine(rr, t, rr, t + m, mark);
        c.drawLine(l, b - m, l, b, mark);
        c.drawLine(l, b, l + m, b, mark);
        c.drawLine(rr - m, b, rr, b, mark);
        c.drawLine(rr, b - m, rr, b, mark);
        c.drawLine(x - 15f, y, x + 15f, y, mark);
        c.drawLine(x, y - 15f, x, y + 15f, mark);
    }

    /** stock ColorUniformityPanelPlacement: 744 x 282 (on a 1920 x 1080 screen), 40 above the bottom or at the top */
    private void drawPanel(Canvas c) {
        float s = getWidth() / 1920f, w = 744f * s, h = 282f * s, x = (getWidth() - w) / 2f;
        float y = ColorUniformity.panelOnTop(editor.mode, editor.col, editor.row) ? 40f * s : getHeight() - h - 40f * s;
        c.drawRoundRect(new RectF(x, y, x + w, y + h), Theme.Radius.PANEL_MT9681 * s, Theme.Radius.PANEL_MT9681 * s, panel);
        float rh = (h - 22f * s) / ROWS;
        int[] rgb = editor.selected();
        String[] label = {getContext().getString(R.string.cu_block_size), getContext().getString(R.string.lumen_m_red), getContext().getString(R.string.lumen_m_green),
                getContext().getString(R.string.lumen_m_blue), getContext().getString(R.string.cu_reset_current)};
        for (int i = 0; i < ROWS; i++) {
            RectF row = new RectF(x + 11f * s, y + 11f * s + i * rh, x + w - 11f * s, y + 11f * s + (i + 1) * rh);
            if (shown == Shown.PANEL && i == panelRow) c.drawRoundRect(row, Theme.Radius.ROW_MT9681_PANEL * s, Theme.Radius.ROW_MT9681_PANEL * s,
                    focus);
            float base = row.centerY() - (text.ascent() + text.descent()) / 2f;
            c.drawText(label[i], row.left + 24f * s, base, text);
            text.setTextAlign(Paint.Align.RIGHT);
            if (i == ROW_MODE) {
                String v = getContext().getString(editor.mode == ColorUniformity.BASIC ? R.string.lumen_m_hdr_basic : R.string.cu_professional);
                float cx = row.right - 24f * s, tw = text.measureText(v), k = 9f * s, cy = row.centerY();
                c.drawText(v, cx - 2f * k - 12f * s, base, text);
                chevron(c, cx - k, cy, k, 1f);                     // the stock arrows: drawn, never text glyphs
                chevron(c, cx - 3f * k - 24f * s - tw, cy, k, -1f);
            } else if (i < ROW_RESET) {
                int v = rgb[i - 1], lo = editor.range[0], hi = editor.range[1];
                c.drawText(String.valueOf(v), row.right - 24f * s, base, text);
                float bl = row.left + w * 0.30f, br = row.right - 110f * s, by = row.centerY();
                c.drawRoundRect(new RectF(bl, by - Theme.Radius.BAR * s, br, by + Theme.Radius.BAR * s),
                        Theme.Radius.BAR * s, Theme.Radius.BAR * s, bar);
                float f = hi > lo ? (v - lo) / (float) (hi - lo) : 1f;
                c.drawRoundRect(new RectF(bl, by - Theme.Radius.BAR * s, bl + (br - bl) * f, by + Theme.Radius.BAR * s),
                        Theme.Radius.BAR * s, Theme.Radius.BAR * s, text);
            }
            text.setTextAlign(Paint.Align.LEFT);
        }
    }

    /** a chevron pointing right (dir 1) or left (-1), its tip at x */
    private void chevron(Canvas c, float x, float y, float k, float dir) {
        arrow.setStrokeWidth(k / 3f);
        c.drawLine(x - dir * k / 2f, y - k, x + dir * k / 2f, y, arrow);
        c.drawLine(x + dir * k / 2f, y, x - dir * k / 2f, y + k, arrow);
    }

    /** a centred card: title (or none), the message, two buttons, the focused one in the accent colour */
    private void dialog(Canvas c, String title, String msg, String a, String b) {
        float s = getWidth() / 1920f, w = 760f * s, x = (getWidth() - w) / 2f;
        String[] lines = wrap(msg, w - 80f * s);
        float h = (title != null ? 70f : 30f) * s + lines.length * 38f * s + 120f * s, y = (getHeight() - h) / 2f;
        c.drawRoundRect(new RectF(x, y, x + w, y + h), Theme.Radius.PANEL * s, Theme.Radius.PANEL * s, panel);
        float ty = y + 56f * s;
        text.setTextAlign(Paint.Align.CENTER);
        dim.setTextAlign(Paint.Align.CENTER);
        if (title != null) {
            text.setTypeface(Ui.font(getContext(), Theme.Text.BODY_STRONG));
            c.drawText(title, x + w / 2f, ty, text);
            text.setTypeface(Ui.font(getContext(), Theme.Text.BODY));
            ty += 50f * s;
        }
        for (String l : lines) {
            c.drawText(l, x + w / 2f, ty, title != null ? dim : text);
            ty += 38f * s;
        }
        float bw = 240f * s, bh = 60f * s, by = y + h - bh - 28f * s, gap = 24f * s;
        RectF ra = new RectF(x + w / 2f - gap / 2f - bw, by, x + w / 2f - gap / 2f, by + bh);
        RectF rb = new RectF(x + w / 2f + gap / 2f, by, x + w / 2f + gap / 2f + bw, by + bh);
        c.drawRoundRect(ra, bh / 2f, bh / 2f, button == 0 ? focus : bar);
        c.drawRoundRect(rb, bh / 2f, bh / 2f, button == 1 ? focus : bar);
        float base = ra.centerY() - (text.ascent() + text.descent()) / 2f;
        c.drawText(a, ra.centerX(), base, text);
        c.drawText(b, rb.centerX(), base, text);
        text.setTextAlign(Paint.Align.LEFT);
        dim.setTextAlign(Paint.Align.LEFT);
    }

    private String[] wrap(String s, float max) {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (String para : s.split("\n")) {
            StringBuilder line = new StringBuilder();
            for (String word : words(para, max)) {
                String sep = para.indexOf(' ') < 0 ? "" : " ";
                String next = line.length() == 0 ? word : line + sep + word;
                if (text.measureText(next) > max && line.length() > 0) {
                    out.add(line.toString());
                    line = new StringBuilder(word);       // a new line
                } else {
                    line = new StringBuilder(next);
                }
            }
            out.add(line.toString());
        }
        return out.toArray(new String[0]);
    }

    /** the words of a line, a word wider than the card cut by characters (Chinese and Japanese have no spaces) */
    private java.util.List<String> words(String para, float max) {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (String w : para.split(" ")) {
            int from = 0;
            for (int i = 1; i <= w.length(); i++) {
                if (i == w.length() || text.measureText(w, from, i + 1) > max) {
                    out.add(w.substring(from, i));
                    from = i;
                }
            }
        }
        return out;
    }
}
