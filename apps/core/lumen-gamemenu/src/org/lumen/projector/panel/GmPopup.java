// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static org.lumen.projector.panel.GmView.ACCENT;
import static org.lumen.projector.panel.GmView.INK;
import static org.lumen.projector.panel.GmView.MUTE;
import static org.lumen.projector.panel.GmView.PANEL;
import static org.lumen.projector.panel.GmView.PERF;
import static org.lumen.projector.panel.GmView.PERF_DARK;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.StaticLayout;
import android.text.TextPaint;

import org.lumen.projector.R;
import org.lumen.ui.Palette;
import org.lumen.ui.theme.Theme;

import java.util.List;

/** The popup above the focused tile: the values of a row, or the page of the crosshair. */
final class GmPopup extends GmPart {
    private final GmDock dock;
    private final Paint aimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint tValue, tPopHead, tPopDesc, tRow, tBadge, tSmallLabel;

    GmPopup(Context cx, GmController ctl, GmMotion motion, GmIcons icons, GmDock dock) {
        super(cx, ctl, motion, icons);
        tValue = GmView.paint(cx, Theme.Text.MENU_VALUE, MUTE);
        tPopHead = GmView.paint(cx, Theme.Text.MENU_SECTION, MUTE);
        tPopDesc = GmView.paint(cx, Theme.Text.MENU_BODY, Palette.alpha(INK, Theme.Alpha.MUTED_GAME_T_POP_DESC));
        tRow = GmView.paint(cx, Theme.Text.MENU_LABEL, INK);
        tBadge = GmView.paint(cx, Theme.Text.MENU_CHIP, PERF);
        tSmallLabel = GmView.paint(cx, Theme.Text.MENU_CAPTION, MUTE);
        this.dock = dock;
    }

    void draw(Canvas c, long now) {
        String k = ctl.popup;
        RectF tr = dock.tileRects.get(k);
        if (tr == null) return;
        boolean aim = GmModel.AIM.equals(k);
        float w = aim ? 520 : 420, pad = 16, inner = w - 2 * pad;
        String head = cx.getString(GmTexts.title(k));
        List<Integer> opts = GmModel.options(k);
        int shown = aim ? 0 : (ctl.prow >= 0 && ctl.prow < opts.size() ? opts.get(ctl.prow) : Math.max(0, ctl.state.get(k)));
        StaticLayout desc = wrap(GmTexts.description(cx, k, shown), tPopDesc, inner - 36, Theme.Text.MENU_BODY.line);
        float h = pad + 8 + 22 + 4 + 2 + Math.max(56, desc.getHeight() + 12);
        if (aim) h += 68 + 30 + 2 * 72 + 10 + 16 + 30 + 44 + 14 + 17 + 68;
        else h += opts.size() * 68;
        h += pad;
        float bottom = dock.frame.top - 16;
        float x = Math.max(40, Math.min(tr.left - 8, 1880 - w));
        c.save();
        c.translate(0, 14 * motion.toPopup(now));
        RectF pr = new RectF(x, bottom - h, x + w, bottom);
        card(c, pr, Theme.Radius.MENU_PANEL);
        float y = pr.top + pad + 8 + 18;
        c.drawText(head, x + pad + 18, y, tPopHead);
        y += 4 + 2 + 8;
        c.save();
        c.translate(x + pad + 18, y);
        desc.draw(c);
        c.restore();
        y += Math.max(56, desc.getHeight() + 12);
        if (aim) drawAimRows(c, x + pad, y, inner);
        else {
            for (int i = 0; i < opts.size(); i++) {
                int ov = opts.get(i);
                boolean sel = ov == ctl.state.get(k), perf = GmModel.isPerf(k, ov);
                RectF row = new RectF(x + pad, y, x + pad + inner, y + 68);
                drawOptionRow(c, row, GmTexts.option(cx, k, ov), motion.row(i, ctl.prow, now), sel, perf);
                y += 68;
            }
        }
        c.restore();
    }

    /**
     * One value row of a popup: {@code f} = accent fill 0..1 (the focused row), {@code sel} = the
     * value in use (the thick dot: white on the accent fill, accent or yellow elsewhere).
     */
    private void drawOptionRow(Canvas c, RectF row, String label, float fo, boolean sel, boolean perf) {
        if (fo > 0.01f) {
            fill.setColor(ACCENT);
            fill.setAlpha(Math.round(255 * fo));
            c.drawRoundRect(row, Theme.Radius.MENU_ROW, Theme.Radius.MENU_ROW, fill);
            fill.setAlpha(255);
        }
        boolean f = fo >= 0.5f;
        float dx = row.left + 18, cy = row.centerY();
        Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        dot.setStyle(Paint.Style.STROKE);
        if (sel) {
            dot.setStrokeWidth(Theme.Stroke.W7);
            dot.setColor(MenuStyle.lerp(perf ? PERF : ACCENT, Theme.Color.WHITE, fo));
            c.drawCircle(dx + 11, cy, 11 - 3.5f, dot);
        } else {
            dot.setStrokeWidth(Theme.Stroke.W2);
            dot.setColor(Theme.Color.WHITE_ART_GAME_OPTION_ROW);
            c.drawCircle(dx + 11, cy, 10, dot);
        }
        tRow.setColor(perf ? MenuStyle.lerp(PERF, INK, fo) : INK);
        float tx = dx + 22 + 16;
        c.drawText(label, tx, cy + 8, tRow);
        if (perf) {
            String b = cx.getString(R.string.lumen_gm_faster);
            float bx = tx + tRow.measureText(label) + 12, bw = tBadge.measureText(b) + 18;
            r.set(bx, cy - 12, bx + bw, cy + 12);
            fill.setColor(f ? PERF : Palette.alpha(PERF, Theme.Alpha.TINT_GAME_FILL));
            c.drawRoundRect(r, Theme.Radius.MENU_CHIP, Theme.Radius.MENU_CHIP, fill);
            tBadge.setColor(f ? PERF_DARK : PERF);
            c.drawText(b, bx + 9, cy + 5, tBadge);
        }
    }

    private void drawAimRows(Canvas c, float x, float y, float w) {
        GmOverlays ov = ctl.overlays;
        boolean on = ov != null && ov.aimOn();
        int style = ov == null ? 1 : ov.aimStyle(), col = ov == null ? 0 : ov.aimColour();
        int colour = GmModel.AIM_COLOURS[col];
        // switch row
        RectF row = new RectF(x, y, x + w, y + 68);
        boolean f0 = ctl.aimRow == GmModel.AIM_ROW_TOGGLE;
        if (f0) { fill.setColor(ACCENT); c.drawRoundRect(row, Theme.Radius.MENU_ROW, Theme.Radius.MENU_ROW, fill); }
        tRow.setColor(INK);
        c.drawText(cx.getString(R.string.lumen_gm_aim), x + 18, row.centerY() + 8, tRow);
        RectF sw = new RectF(row.right - 18 - 56, row.centerY() - 16, row.right - 18, row.centerY() + 16);
        fill.setColor(on ? (f0 ? Theme.Color.WHITE_ART_GAME_AIM_ROWS_B : ACCENT) : Theme.Color.WHITE_ART);
        c.drawRoundRect(sw, Theme.Radius.MENU_BAR, Theme.Radius.MENU_BAR, fill);
        fill.setColor(on && f0 ? ACCENT : Theme.Color.WHITE);
        c.drawCircle(on ? sw.right - 16 : sw.left + 16, sw.centerY(), 13, fill);
        y += 68;
        // styles
        boolean f1 = ctl.aimRow == GmModel.AIM_ROW_STYLE;
        tSmallLabel.setColor(f1 ? Theme.Color.WHITE : MUTE);
        c.drawText(cx.getString(R.string.lumen_gm_aim_style), x + 18, y + 22, tSmallLabel);
        y += 30;
        float gap = 10, cw = (w - 16 - 4 * gap) / 5;
        for (int i = 0; i < GmModel.AIM_STYLES; i++) {
            float gx = x + 8 + (i % 5) * (cw + gap), gy = y + (i / 5) * (72 + gap);
            RectF cell = new RectF(gx, gy, gx + cw, gy + 72);
            boolean fc = f1 && i == style;
            if (fc) {
                c.save();
                c.scale(1.08f, 1.08f, cell.centerX(), cell.centerY());
            }
            fill.setColor(fc ? ACCENT : Theme.Color.WHITE_ART_GAME_AIM_ROWS);
            c.drawRoundRect(cell, Theme.Radius.MENU_TILE, Theme.Radius.MENU_TILE, fill);
            if (i == style && !fc) ring(c, cell, Theme.Radius.MENU_TILE, Theme.Stroke.W2_5, Theme.Color.WHITE_ART_GAME_AIM_ROWS_A);
            // the blue colour vanishes on the accent fill of the focused cell: draw that one white
            int glyph = fc && col == 2 ? Theme.Color.WHITE : colour;
            GmOverlays.drawAim(c, i, glyph, cell.centerX(), cell.centerY(), 46, aimPaint, false);
            if (fc) c.restore();
        }
        y += 2 * 72 + gap + 16;
        // colours
        boolean f2 = ctl.aimRow == GmModel.AIM_ROW_COLOUR;
        tSmallLabel.setColor(f2 ? Theme.Color.WHITE : MUTE);
        c.drawText(cx.getString(R.string.lumen_gm_aim_colour), x + 18, y + 22, tSmallLabel);
        y += 30;
        for (int i = 0; i < GmModel.AIM_COLOURS.length; i++) {
            float sx = x + 18 + 22 + i * (44 + 14), sy = y + 22;
            boolean fc = f2 && i == col;
            float rad = fc ? 22 * 1.18f : 22;
            if (i == col || fc) {
                fill.setColor(fc ? ACCENT : Theme.Color.WHITE_ART_GAME_AIM_ROWS_FILL);
                c.drawCircle(sx, sy, rad + 5.5f, fill);
                fill.setColor(Palette.alpha(PANEL, Theme.Alpha.OPAQUE));
                c.drawCircle(sx, sy, rad + 3, fill);
            }
            fill.setColor(GmModel.AIM_COLOURS[i]);
            c.drawCircle(sx, sy, rad, fill);
        }
        y += 44 + 14;
        fill.setColor(Theme.Color.WHITE_ART_GAME_FILL);
        c.drawRect(x + 18, y + 8, x + w - 18, y + 9, fill);
        y += 17;
        // move row
        boolean f3 = ctl.aimRow == GmModel.AIM_ROW_MOVE;
        RectF mr = new RectF(x, y, x + w, y + 68);
        if (f3) { fill.setColor(ACCENT); c.drawRoundRect(mr, Theme.Radius.MENU_ROW, Theme.Radius.MENU_ROW, fill); }
        tRow.setColor(INK);
        c.drawText(cx.getString(R.string.lumen_gm_aim_move), x + 18, mr.centerY() + 8, tRow);
        if (ctl.moving) {
            String hint = cx.getString(R.string.lumen_gm_aim_move_hint);
            tValue.setColor(f3 ? Theme.Color.WHITE_ART_GAME_T_VALUE : MUTE);
            c.drawText(hint, mr.right - 18 - tValue.measureText(hint), mr.centerY() + 6, tValue);
        } else {
            drawIcon(c, "move", mr.right - 18 - 22, mr.centerY() - 11, 22, f3 ? Theme.Color.WHITE_ART_GAME_T_VALUE : MUTE);
        }
    }
}
