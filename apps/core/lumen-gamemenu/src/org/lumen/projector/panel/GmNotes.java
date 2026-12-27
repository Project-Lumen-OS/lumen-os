// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static org.lumen.projector.panel.GmView.ACCENT;
import static org.lumen.projector.panel.GmView.INK;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.View;

import org.lumen.icons.IconText;
import org.lumen.projector.R;
import org.lumen.ui.Palette;
import org.lumen.ui.theme.Theme;

/** What stands over the menu or in its place: the Turbo question, a note, the first time hint and the band of the screen shift. */
final class GmNotes extends GmPart {
    private final Paint shiftPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint tConfirmTitle, tConfirmText, tButton, tToast, tHint, tShift;

    GmNotes(Context cx, GmController ctl, GmMotion motion, GmIcons icons) {
        super(cx, ctl, motion, icons);
        tConfirmTitle = GmView.paint(cx, Theme.Text.MENU_TITLE, INK);
        tConfirmText = GmView.paint(cx, Theme.Text.MENU_BODY, Palette.alpha(INK, Theme.Alpha.MUTED_GAME_T_POP_DESC));
        tButton = GmView.paint(cx, Theme.Text.MENU_BUTTON, INK);
        tToast = GmView.paint(cx, Theme.Text.MENU_BODY, INK);
        tHint = GmView.paint(cx, Theme.Text.MENU_HINT, Palette.alpha(INK, Theme.Alpha.MUTED_GAME_CHIP));
        tShift = GmView.paint(cx, Theme.Text.HINT, Theme.Color.WHITE_MUTED);          // stock ScreenOffsetDialog: 32 px, white_65
    }

    void drawConfirm(Canvas c) {
        fill.setColor(Theme.Color.BLACK_SCRIM_GAME_CONFIRM);
        c.drawRect(0, 0, 1920, 1080, fill);
        float w = 640, pad = 30;
        StaticLayout msg = wrap(cx.getString(R.string.lumen_gm_turbo_msg), tConfirmText, w - 2 * pad - 16, Theme.Text.MENU_BODY.line);
        float h = pad + 40 + 10 + msg.getHeight() + 22 + 68 + pad;
        RectF cr = new RectF(960 - w / 2, 540 - h / 2, 960 + w / 2, 540 + h / 2);
        card(c, cr, Theme.Radius.MENU_PANEL_GAME_STATUS);
        c.drawText(cx.getString(R.string.lumen_gm_turbo_title), cr.left + pad + 8, cr.top + pad + 30, tConfirmTitle);
        c.save();
        c.translate(cr.left + pad + 8, cr.top + pad + 50);
        msg.draw(c);
        c.restore();
        float by = cr.bottom - pad - 68, bw = (w - 2 * pad - 14) / 2;
        String[] labels = {cx.getString(R.string.lumen_gm_turbo_ok), cx.getString(R.string.lumen_m_cancel)};
        for (int i = 0; i < 2; i++) {
            RectF b = new RectF(cr.left + pad + i * (bw + 14), by, cr.left + pad + i * (bw + 14) + bw, by + 68);
            boolean f = i == ctl.confirmIdx;
            c.save();
            if (f) c.scale(1.04f, 1.04f, b.centerX(), b.centerY());
            fill.setColor(f ? ACCENT : Theme.Color.WHITE_TINT_GAME_CHIP);
            c.drawRoundRect(b, Theme.Radius.MENU_BUTTON, Theme.Radius.MENU_BUTTON, fill);
            tButton.setColor(INK);
            c.drawText(labels[i], b.centerX() - tButton.measureText(labels[i]) / 2, b.centerY() + 8, tButton);
            c.restore();
        }
    }

    void drawToast(Canvas c) {
        String t = ctl.toast;
        float tw = Math.min(1200, tToast.measureText(t));
        StaticLayout l = wrap(t, tToast, tw + 1, Theme.Text.MENU_BODY.line);
        float w = 26 + 28 + 12 + tw + 26, h = Math.max(60, l.getHeight() + 32);
        RectF tr = new RectF(960 - w / 2, 250, 960 + w / 2, 250 + h);
        card(c, tr, Theme.Radius.MENU_PANEL_GAME_TOAST);
        drawIcon(c, GmSign.INFO, tr.left + 26, tr.centerY() - 14, 28, INK);
        c.save();
        c.translate(tr.left + 26 + 28 + 12, tr.centerY() - l.getHeight() / 2f);
        l.draw(c);
        c.restore();
    }

    /**
     * The screen shift band (stock ScreenOffsetDialog): the picture's area in #80000000 with a 6 px white frame, an
     * up arrow 40 px under its top, the hint row and a down arrow above its bottom; nothing else of the menu.
     */
    void drawShift(Canvas c) {
        if (ctl.shiftTop < 0) return;                       // the first read is on its way
        float top = ctl.shiftTop, bottom = ctl.shiftTop + ctl.shiftH;
        shiftPaint.setStyle(Paint.Style.FILL);
        shiftPaint.setColor(Theme.Color.BLACK_SCRIM_GAME_SHIFT);
        c.drawRect(0, top, 1920, bottom, shiftPaint);
        shiftPaint.setStyle(Paint.Style.STROKE);
        shiftPaint.setStrokeWidth(Theme.Stroke.W6);
        shiftPaint.setColor(Theme.Color.WHITE);
        c.drawRect(3, top + 3, 1917, bottom - 3, shiftPaint);
        drawShiftArrow(c, -90, top + 40 + 17);            // stock arrow_up_screen_offset 54 x 34, 40 under the top
        drawShiftArrow(c, 90, bottom - 40 - 17);
        CharSequence move = IconText.keys(cx, cx.getString(R.string.lumen_gm_so_move));
        String reset = cx.getString(R.string.lumen_gm_so_reset);
        float gap = 48, wm = tShift.measureText(move.toString()), wr = tShift.measureText(reset);
        float y = bottom - 40 - 34 - 90, x = 960 - (wm + gap + wr) / 2;
        boolean rtl = cx.getResources().getConfiguration().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        IconText.draw(c, move, rtl ? x + wr + gap : x, y, tShift);   // the move hint first in reading order
        c.drawText(reset, rtl ? x : x + wm + gap, y, tShift);
    }

    /** A 54 px chevron (lumen-icons chevron_right turned by {@code deg}) centred at (960, cy). */
    private void drawShiftArrow(Canvas c, float deg, float cy) {
        Drawable d = cx.getDrawable(R.drawable.lumen_ic_chevron_right);
        if (d == null) return;
        c.save();
        c.rotate(deg, 960, cy);
        d.setBounds(960 - 27, Math.round(cy - 27), 960 + 27, Math.round(cy + 27));
        d.setTint(Theme.Color.WHITE);
        d.draw(c);
        c.restore();
    }

    void drawHint(Canvas c) {
        String t = cx.getString(R.string.lumen_gm_hint_first);
        float w = 22 + 26 + 10 + tHint.measureText(t) + 22;
        RectF hr = new RectF(1880 - w, 40, 1880, 40 + 56);
        card(c, hr, Theme.Radius.MENU_PANEL_GAME_HINT);
        drawIcon(c, GmSign.GEAR, hr.left + 22, hr.centerY() - 13, 26, INK);
        c.drawText(t, hr.left + 22 + 26 + 10, hr.centerY() + 7, tHint);
    }
}
