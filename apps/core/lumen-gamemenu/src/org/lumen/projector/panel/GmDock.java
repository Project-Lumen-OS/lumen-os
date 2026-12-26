// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static org.lumen.projector.panel.GmView.ACCENT;
import static org.lumen.projector.panel.GmView.INK;
import static org.lumen.projector.panel.GmView.MUTE;
import static org.lumen.projector.panel.GmView.PERF;
import static org.lumen.projector.panel.GmView.PERF_DARK;
import static org.lumen.projector.panel.GmView.TILE;
import static org.lumen.projector.panel.GmView.TILE_HI;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;

import org.lumen.projector.R;
import org.lumen.ui.theme.Theme;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The dock with its groups and tiles, and the presets above it. */
final class GmDock extends GmPart {
    private static final float TILE_W = 164, TILE_H = 172, DOCK_LEFT = 43, DOCK_BOTTOM = 1044, LABEL_H = 33;
    private static final float TILE_GAP = Theme.Space.MENU_ITEM_GAP_GAME, GROUP_GAP = Theme.Space.MENU_SECTION_GAP_GAME, DOCK_PAD_X = Theme.Space.MENU_LIST_PAD_GAME,
            DOCK_PAD_B = Theme.Space.MENU_LIST_PAD_GAME, DOCK_PAD_T = Theme.Space.MENU_LIST_PAD;
    final RectF frame = new RectF();
    /** The place of each tile. */
    final Map<String, RectF> tileRects = new HashMap<>();

    private final TextPaint tGroup, tTitle, tValue, tValueBold, tPreset, tPresetLabel;

    GmDock(Context cx, GmController ctl, GmMotion motion, GmIcons icons) {
        super(cx, ctl, motion, icons);
        tGroup = GmView.paint(cx, Theme.Text.MENU_SECTION, MUTE);
        tTitle = GmView.paint(cx, Theme.Text.MENU_LABEL_GAME, INK);           // a tile title: the fit's two-line start
        tValue = GmView.paint(cx, Theme.Text.MENU_VALUE, MUTE);
        tValueBold = GmView.paint(cx, Theme.Text.MENU_VALUE, PERF_DARK);   // the value on a lit speed tile
        tPreset = GmView.paint(cx, Theme.Text.MENU_LABEL, INK);
        tPresetLabel = GmView.paint(cx, Theme.Text.MENU_CAPTION, MUTE);
    }

    /** Where everything of the dock stands now: the tiles that this unit shows. */
    void place() {
        List<String[]> groups = GmModel.visibleGroups(GameMenu.CAPS);
        int n = 0;
        for (String[] g : groups) n += g.length - 1;
        float avail = 1920 - 2 * DOCK_LEFT - 2 * DOCK_PAD_X - GROUP_GAP * Math.max(0, groups.size() - 1)
                - TILE_GAP * Math.max(0, n - groups.size());
        float tw = n == 0 ? TILE_W : Math.min(TILE_W, avail / n);
        float tilesBottom = DOCK_BOTTOM - DOCK_PAD_B, tilesTop = tilesBottom - TILE_H;
        float x = DOCK_LEFT + DOCK_PAD_X;
        tileRects.clear();
        for (int g = 0; g < groups.size(); g++) {
            String[] row = groups.get(g);
            for (int i = 1; i < row.length; i++) {
                tileRects.put(row[i], new RectF(x, tilesTop, x + tw, tilesBottom));
                x += tw + (i < row.length - 1 ? TILE_GAP : 0);
            }
            if (g < groups.size() - 1) x += GROUP_GAP;
        }
        frame.set(DOCK_LEFT, tilesTop - LABEL_H - DOCK_PAD_T, x + DOCK_PAD_X, DOCK_BOTTOM);
    }

    void drawPresets(Canvas c, long now) {
        String label = cx.getString(R.string.lumen_gm_presets);
        float x0 = 43, bottom = 780, h = 76;
        float w = 10 + 14 + tPresetLabel.measureText(label) + 10;
        float[] pw = new float[GmModel.PRESETS];
        for (int p = 0; p < GmModel.PRESETS; p++) {
            pw[p] = 16 + 26 + 10 + tPreset.measureText(ctl.presetName(p)) + 22;
            w += pw[p] + (p > 0 ? 10 : 0);
        }
        w += 10;
        r.set(x0, bottom - h, x0 + w, bottom);
        card(c, r, Theme.Radius.MENU_PANEL);
        c.drawText(label, x0 + 10 + 14, bottom - h / 2 + 6, tPresetLabel);
        float x = x0 + 10 + 14 + tPresetLabel.measureText(label) + 10;
        int match = GmModel.presetMatch(ctl.state, GameMenu.CAPS);
        for (int p = 0; p < GmModel.PRESETS; p++) {
            String id = "p:" + p;
            float f = motion.focus(id, now);
            RectF pr = new RectF(x, bottom - h + 10, x + pw[p], bottom - 10);
            float sc = 1 + 0.08f * f;
            c.save();
            c.scale(sc, sc, pr.centerX(), pr.centerY());
            fill.setColor(MenuStyle.lerp(TILE, ACCENT, f));
            if (f > 0.01f) fill.setShadowLayer(Theme.Elevation.E15 * f, 0, Theme.Elevation.E12 * f, glow(f));
            c.drawRoundRect(pr, Theme.Radius.MENU_ROW, Theme.Radius.MENU_ROW, fill);
            fill.clearShadowLayer();
            if (match == p && f < 0.5f) ring(c, pr, Theme.Radius.MENU_ROW, Theme.Stroke.W2, Theme.Color.WHITE_HAIRLINE_GAME);
            boolean perf = p == GmModel.P_COMPETE;
            drawIcon(c, id, pr.left + 16, pr.centerY() - 13, 26, perf ? MenuStyle.lerp(PERF, Theme.Color.PERF_FOCUSED, f) : INK);
            tPreset.setColor(INK);
            c.drawText(ctl.presetName(p), pr.left + 16 + 26 + 10, pr.centerY() + 7, tPreset);
            c.restore();
            x += pw[p] + 10;
        }
    }

    void draw(Canvas c, long now) {
        card(c, frame, Theme.Radius.MENU_PANEL_GAME_STATUS);
        // the group of the focused tile has a white label, also while its popup is open
        String focused = ctl.zone == GmModel.Z_DOCK ? ctl.focusedTile() : null;
        int[] groupNames = {R.string.lumen_gm_group_speed, R.string.lumen_gm_group_picture, R.string.lumen_gm_group_sound,
                R.string.lumen_gm_group_overlay, R.string.lumen_m_hdr_menu};
        for (String[] row : GmModel.visibleGroups(GameMenu.CAPS)) {
            RectF first = tileRects.get(row[1]);
            boolean cur = false;
            for (int i = 1; i < row.length; i++) if (row[i].equals(focused)) cur = true;
            tGroup.setColor(cur ? Theme.Color.WHITE : MUTE);
            c.drawText(cx.getString(groupNames[Integer.parseInt(row[0])]), first.left + 4, first.top - 12 - 4, tGroup);
        }
        // unfocused tiles first, the focused one last (it grows over its neighbours)
        String top = null;
        for (String k : GmModel.visibleOrder(GameMenu.CAPS)) {
            if (motion.focused("t:" + k) && ctl.zone == GmModel.Z_DOCK) { top = k; continue; }
            drawTile(c, k, now);
        }
        if (top != null) drawTile(c, top, now);
    }

    private void drawTile(Canvas c, String k, long now) {
        RectF tr = tileRects.get(k);
        if (tr == null) return;
        String id = "t:" + k;
        float f = motion.focus(id, now);
        // the tile of the open popup keeps its focus scale and glow on the lighter tile colour
        boolean open = ctl.popup != null && k.equals(ctl.popup);
        int v = ctl.state.get(k);
        boolean perf = GmModel.isPerf(k, v);
        float sc = 1 + 0.08f * f;
        c.save();
        c.scale(sc, sc, tr.centerX(), tr.centerY());
        fill.setColor(open ? MenuStyle.lerp(TILE, TILE_HI, f) : MenuStyle.lerp(TILE, ACCENT, f));
        if (f > 0.01f) fill.setShadowLayer(Theme.Elevation.E18 * f, 0, Theme.Elevation.E16 * f, glow(f));
        c.drawRoundRect(tr, Theme.Radius.MENU_TILE_GAME, Theme.Radius.MENU_TILE_GAME, fill);
        fill.clearShadowLayer();
        int iconCol = perf ? MenuStyle.lerp(PERF, Theme.Color.WHITE, f) : INK;
        drawIcon(c, id, tr.left + 15, tr.top + 18, 40, iconCol);
        // title: up to two lines, smaller type if a language needs it (never cut)
        String title = cx.getString(GmTexts.title(k));
        float boxW = tr.width() - 30;
        StaticLayout sl = fitTitle(title, boxW);
        String val = GmTexts.value(cx, k, v, ctl.arRaw, ctl.loaded);
        float valY = tr.bottom - 16;
        float titleBottom = valY - 16 - 7;
        c.save();
        c.translate(tr.left + 15, titleBottom - sl.getHeight());
        sl.draw(c);
        c.restore();
        // the value: MENU_VALUE, smaller down to MENU_HINT where a narrow tile needs it (Russian «Настроить» on 15 tiles),
        // and a value still too wide fades out at its end: never past the tile. One short word, so it may come closer
        // to the tile's right edge than the title's lines (8 px)
        float valW = tr.width() - 15 - 8;
        if (perf && f > 0.5f) {
            float chipText = valW - 18;                     // the chip's 9 px each side of its value
            tValueBold.setTextSize(MenuLayout.fitSize(tValueBold.measureText(val), chipText, Theme.Text.MENU_VALUE.size,
                    Theme.Text.MENU_HINT.size));
            float w = Math.min(valW, tValueBold.measureText(val) + 18 + 1);    // drawValue fits it again inside
            r.set(tr.left + 15, valY - 17, tr.left + 15 + w, valY + 6);
            fill.setColor(PERF);
            c.drawRoundRect(r, Theme.Radius.MENU_CHIP, Theme.Radius.MENU_CHIP, fill);
            drawValue(c, val, tValueBold, tr.left + 15 + 9, w - 18, valY);
        } else {
            tValue.setColor(perf ? PERF : MenuStyle.lerp(MUTE, Theme.Color.WHITE_MUTED_GAME_TILE, f));
            drawValue(c, ctl.pending.contains(k) ? val + " \u2026" : val, tValue, tr.left + 15, valW, valY);
        }
        c.restore();
    }

    /**
     * A tile's value in its box {@code boxW} wide: MENU_VALUE, smaller in proportion down to MENU_HINT where it needs
     * (MenuLayout.fitSize); a value still too wide fades out at its end (a gradient on the paint, no layer: 15 tiles
     * redraw every frame of a focus move) and stops at the box.
     */
    private static void drawValue(Canvas c, String t, TextPaint p, float x, float boxW, float base) {
        float size = MenuLayout.fitSize(p.measureText(t), boxW, Theme.Text.MENU_VALUE.size, Theme.Text.MENU_HINT.size);
        p.setTextSize(size);
        while (size > Theme.Text.MENU_HINT.size && p.measureText(t) > boxW) {    // widths are not exactly linear in size
            size = Math.max(Theme.Text.MENU_HINT.size, size - 0.5f);
            p.setTextSize(size);
        }
        if (p.measureText(t) > boxW + 0.5f) {
            int col = p.getColor();
            p.setShader(new LinearGradient(x + boxW - MenuLayout.FADE, 0, x + boxW, 0, col, col & 0x00FFFFFF, Shader.TileMode.CLAMP));
            c.save();
            c.clipRect(x, base - 40, x + boxW, base + 12);
            c.drawText(t, x, base, p);
            c.restore();
            p.setShader(null);
        } else {
            c.drawText(t, x, base, p);
        }
        p.setTextSize(Theme.Text.MENU_VALUE.size);
    }

    private final Map<String, StaticLayout> titleCache = new HashMap<>();

    /**
     * A tile title: two lines at the largest size from 17 down to 12, else three lines (15 tiles leave 74 px
     * for long single words: Russian, German, French). A line may end only at a space, a hyphen, a soft hyphen or a
     * hyphen the layout drew itself (the paint carries the UI language, so its hyphenator splits a long word), never a
     * word cut in the middle.
     */
    private StaticLayout fitTitle(String t, float w) {
        String key = t + "|" + Math.round(w);
        StaticLayout l = titleCache.get(key);
        if (l != null) return l;
        TextPaint p = new TextPaint(tTitle);
        p.setTextLocales(cx.getResources().getConfiguration().getLocales());
        outer:
        for (int lines = 2; lines <= 3; lines++) {
            for (float size = lines == 2 ? Theme.Text.MENU_LABEL_GAME.size : Theme.Text.MENU_LABEL_GAME_3_LINES.size;
                    size >= Theme.Text.MENU_LABEL_GAME_FIT_MIN.size; size -= 1) {
                p.setTextSize(size);
                l = StaticLayout.Builder.obtain(t, 0, t.length(), p, Math.max(1, Math.round(w)))
                        .setLineSpacing(0, Theme.Text.MENU_LABEL_GAME.lineSpacing()).setIncludePad(false)
                        .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NORMAL)
                        .setBreakStrategy(Layout.BREAK_STRATEGY_HIGH_QUALITY).build();
                if (titleFits(l, t, p, w, lines)) break outer;
            }
        }
        titleCache.put(key, l);
        return l;
    }

    private static boolean titleFits(StaticLayout l, String t, TextPaint p, float w, int lines) {
        if (l.getLineCount() > lines) return false;
        for (int i = 0; i < l.getLineCount(); i++) {
            if (l.getLineWidth(i) > w + 0.5f) return false;
            int end = l.getLineEnd(i);
            if (i < l.getLineCount() - 1 && end > 0 && end < t.length()) {
                char ch = t.charAt(end - 1);
                boolean drawnHyphen = l.getLineWidth(i) - p.measureText(t, l.getLineStart(i), end) > p.getTextSize() * 0.15f;
                if (!Character.isWhitespace(ch) && ch != '-' && ch != '\u00AD' && !isCjk(t.charAt(end)) && !drawnHyphen) return false;
            }
        }
        return true;
    }

    private static boolean isCjk(char c) {
        Character.UnicodeScript sc = Character.UnicodeScript.of(c);
        return sc == Character.UnicodeScript.HAN || sc == Character.UnicodeScript.HIRAGANA
                || sc == Character.UnicodeScript.KATAKANA || sc == Character.UnicodeScript.HANGUL;
    }
}
