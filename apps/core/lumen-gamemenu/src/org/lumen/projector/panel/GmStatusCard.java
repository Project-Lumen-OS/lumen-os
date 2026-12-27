// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static org.lumen.projector.panel.GmView.ACCENT;
import static org.lumen.projector.panel.GmView.INK;
import static org.lumen.projector.panel.GmView.MUTE;
import static org.lumen.projector.panel.GmView.PERF;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.text.TextPaint;

import org.lumen.projector.R;
import org.lumen.ui.Palette;
import org.lumen.ui.theme.Theme;

import java.util.ArrayList;
import java.util.List;

/** The card of the device at the top left: its controller or a computer icon on a soft glow, its name, its input and the live chips. */
final class GmStatusCard extends GmPart {
    private final TextPaint tName, tSub, tChip;

    GmStatusCard(Context cx, GmController ctl, GmMotion motion, GmIcons icons) {
        super(cx, ctl, motion, icons);
        tName = GmView.paint(cx, Theme.Text.MENU_TITLE, INK);
        tSub = GmView.paint(cx, Theme.Text.MENU_CAPTION, MUTE);
        tChip = GmView.paint(cx, Theme.Text.MENU_CHIP, Palette.alpha(INK, Theme.Alpha.MUTED_GAME_CHIP));
        tChip.setFontFeatureSettings("'tnum', 'cv11', 'ss03'");
    }

    /** {@code still}: the still picture stands in the slot, null while the turning model draws itself over it. */
    void draw(Canvas c, GmPicture still, long now) {
        String name = ctl.cecName != null ? ctl.cecName : "HDMI " + ctl.port;
        // what the device is comes from the device itself, never from a theme picked in the menu
        String sub = "HDMI " + ctl.port + (GmTheme.isConsole(ctl.autoTheme) ? ", " + cx.getString(R.string.lumen_gm_kind_console)
                : GmTheme.isKnownComputer(ctl.autoTheme) ? ", " + cx.getString(R.string.lumen_gm_kind_computer) : "");
        List<Chip> chips = chips();
        float chipsW = 0;
        for (Chip ch : chips) chipsW += ch.w + 8;
        float textW = Math.max(Math.max(tName.measureText(name), tSub.measureText(sub)), chipsW - 8);
        float x0 = 40, y0 = 40, w = 10 + 250 + 22 + textW + 30, h = 178;
        r.set(x0, y0, x0 + w, y0 + h);
        card(c, r, Theme.Radius.MENU_PANEL_GAME_STATUS);
        // picture slot with the glow
        RectF slot = new RectF(x0 + 10, y0 + 14, x0 + 260, y0 + 164);
        int glow = GmTheme.glow(ctl.theme);
        float gx = slot.centerX(), gy = slot.top + slot.height() * 0.46f;
        fill.setShader(new RadialGradient(gx, gy, slot.width() * 0.62f,
                new int[] {(0x61 << 24) | (glow & 0xFFFFFF), (glow & 0xFFFFFF)}, new float[] {0f, 1f}, Shader.TileMode.CLAMP));
        c.save();
        c.clipRect(slot);
        c.drawRoundRect(slot, Theme.Radius.MENU_BAR_GAME, Theme.Radius.MENU_BAR_GAME, fill);
        fill.setShader(null);
        if (GmTheme.isConsole(ctl.theme) && still != null) {
            Bitmap b = still.bitmap();
            if (b != null) {
                float s = Math.min(slot.width() / b.getWidth(), slot.height() / b.getHeight());
                float bw = b.getWidth() * s, bh = b.getHeight() * s;
                r.set(slot.centerX() - bw / 2, slot.centerY() - bh / 2, slot.centerX() + bw / 2, slot.centerY() + bh / 2);
                fill.setFilterBitmap(true);
                c.drawBitmap(b, null, r, fill);
            }
        } else {
            GmSign computer = GmSign.computer(ctl.theme);
            Drawable d = computer == null ? null : icons.get(computer);
            if (d != null) {
                float sz = 92;
                d.setBounds(Math.round(slot.centerX() - sz / 2), Math.round(slot.centerY() - sz / 2),
                        Math.round(slot.centerX() + sz / 2), Math.round(slot.centerY() + sz / 2));
                d.setTint(INK);
                d.draw(c);
            }
        }
        c.restore();
        float tx = x0 + 10 + 250 + 22;
        c.drawText(name, tx, y0 + 14 + 44, tName);
        c.drawText(sub, tx, y0 + 14 + 76, tSub);
        float chipX = tx, chipY = y0 + 14 + 96;
        for (Chip ch : chips) {
            drawChip(c, ch, chipX, chipY, now);
            chipX += ch.w + 8;
        }
    }

    private static final class Chip {
        String text;
        int kind;          // 0 plain, 1 on (accent), 2 perf (yellow)
        boolean live, zap;
        float w;
    }

    private Chip chip(String t, int kind, boolean live, boolean zap) {
        Chip ch = new Chip();
        ch.text = t;
        ch.kind = kind;
        ch.live = live;
        ch.zap = zap;
        ch.w = 26 + tChip.measureText(t) + (live ? 15 : 0) + (zap ? 25 : 0);
        return ch;
    }

    /** Only what the HAL reports: signal (662), HDR (620), ALLM (310), VRR (300), speed (647). */
    private List<Chip> chips() {
        List<Chip> l = new ArrayList<>();
        GameMenu.Snap s = ctl.snap;
        if (s == null) return l;
        if (s.width > 0 && s.height > 0) {
            int hz = GmModel.fpsShown(s.frameCenti);
            // the resolution as one left-to-right run (an Arabic chip showed 2160 x 3840 without the isolate)
            String res = "\u2066" + s.width + " \u00D7 " + s.height + "\u2069"
                    + (hz > 0 ? ", " + cx.getString(R.string.lumen_gm_chip_hz, hz) : "");
            l.add(chip(res, 0, false, false));
        }
        String hdr = GmTexts.hdr(s.hdr);
        if (hdr != null) l.add(chip(hdr, s.hdr == GmModel.HDR_SDR ? 0 : 1, false, false));
        if (Boolean.TRUE.equals(s.allm)) l.add(chip("ALLM", 1, true, false));
        if (GameMenu.CAPS.visible(GmItem.VRR) && ctl.state.get(GmItem.VRR) == 1) l.add(chip("VRR", 2, false, false));
        int lat = ctl.state.get(GmItem.LAT);
        if (lat != GmModel.BAD) {
            l.add(chip(GmTexts.option(cx, GmItem.LAT, lat), lat == 1 ? 2 : 0, false, true));
        }
        return l;
    }

    private void drawChip(Canvas c, Chip ch, float x, float y, long now) {
        int bg = ch.kind == 1 ? Palette.alpha(ACCENT, Theme.Alpha.TINT_GAME_CHIP_A) : ch.kind == 2 ? Palette.alpha(PERF, Theme.Alpha.TINT_GAME_FILL) : Theme.Color.WHITE_TINT_GAME_CHIP;
        int fg = ch.kind == 1 ? Theme.Color.GAME_CHIP_TEXT : ch.kind == 2 ? PERF : Palette.alpha(INK, Theme.Alpha.MUTED_GAME_CHIP);
        r.set(x, y, x + ch.w, y + 34);
        fill.setColor(bg);
        c.drawRoundRect(r, Theme.Radius.MENU_CHIP_GAME_CHIP, Theme.Radius.MENU_CHIP_GAME_CHIP, fill);
        float tx = x + 13;
        if (ch.live) {
            float ph = (now % 1600) / 1600f;
            float op = 0.25f + 0.75f * (float) (0.5 + 0.5 * Math.cos(ph * 2 * Math.PI));
            fill.setColor(fg);
            fill.setAlpha(Math.round(255 * op));
            c.drawCircle(tx + 4, y + 17, 4, fill);
            fill.setAlpha(255);
            tx += 15;
        }
        if (ch.zap) {
            Drawable d = icons.get(GmSign.SPEED);
            if (d != null) {
                d.setBounds(Math.round(tx - 2), Math.round(y + 8), Math.round(tx + 16), Math.round(y + 26));
                d.setTint(fg);
                d.draw(c);
            }
            tx += 25;
        }
        tChip.setColor(fg);
        c.drawText(ch.text, tx, y + 23.5f, tChip);
    }
}
