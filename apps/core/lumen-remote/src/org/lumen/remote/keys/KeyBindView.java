// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote.keys;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.View;

import org.lumen.ui.Inter;
import org.lumen.ui.Palette;
import org.lumen.ui.theme.Theme;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.lumen.ui.theme.TextStyle;

/**
 * Draws KeyScreen full screen in the Lumen TV look (the theme: one accent, dark panels, Inter) with the stock Android TV
 * list rows: an icon at the start of every row (an app's icon, an action's own icon on a tile, a mark on the list
 * rows), the focused row in the Lumen menus' focus (lumen-ui Palette pfocus under onPfocus text), a radio button at the end of each entry of the one-choice list, a
 * chevron on a row that opens a page. The icons are the Lumen vector icons (KeyIcons). Also the remote picture while
 * it waits for a key and the short notes. Laid out on a 1920 x 1080 grid scaled to the window. In a right to left
 * language the page mirrors (icons and names at the right, the radio and chevron at the left, the names right-aligned);
 * its texts, app icons and Lumen icons other than the chevron are drawn the right way round in their mirrored places.
 */
final class KeyBindView extends View {
    private static final Palette DARK = Palette.of(true);
    /**
     * The page and its rows: the dark field and panel of the Lumen look; the 1.x texts and done note; the warning note
     * in the one warm yellow of the Lumen look (Boost's text colour).
     */
    static final int BACKGROUND = DARK.bg, ROW = DARK.panel;
    static final int ACCENT = Theme.Color.LUMEN_BLUE;
    static final int TITLE = Theme.Color.TITLE_1X, BODY = Theme.Color.BODY_1X, MUTED = Theme.Color.MUTED_1X;
    static final int WARN = Theme.Color.BOOST_TEXT, GOOD = Theme.Color.GOOD_1X;
    /**
     * The focused row and its text and icons: the focused panel row of every Lumen menu on this dark page (white text
     * on the Lumen blue read as white on light cyan on a projector wall, a tester 2026-11-19).
     */
    static final int FOCUS = DARK.pfocus, ON_FOCUS = DARK.onPfocus;
    /** The tile behind an action's icon: on a plain row, on the focused row. */
    static final int TILE = Theme.Color.TILE_1X, TILE_FOCUSED = Palette.alpha(ON_FOCUS, Theme.Alpha.TINT);
    static final float LEFT = 160, TOP = 250, ROW_H = 88, GAP = Theme.Space.ITEM_GAP_KEYS, ROW_W = 1100, RADIUS = Theme.Radius.ROW_KEYS;
    /** Start icon: a tile of ICON or a MARK centred in the same slot, so every label starts at TEXT. */
    static final float ICON = 56, MARK = 40, END_MARK = 44, VALUE_ICON = 44, SLOT = LEFT + 28, TEXT = SLOT + ICON + 24,
            END = LEFT + ROW_W - 28;
    static final int VISIBLE = 7;
    /** The row under the last visible one shows its top, fading into the background: there is more below. */
    private static final float FADE = 72;

    private final KeyScreen screen;
    private final KeyScreen.Env env;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Map<String, Drawable> apps = new HashMap<>();
    private final Map<Integer, Drawable> vectors = new HashMap<>();
    private final RectF box = new RectF();
    private float s = 1;
    private int first;
    private boolean rtl;

    KeyBindView(Context c, KeyScreen screen, KeyScreen.Env env) {
        super(c);
        this.screen = screen;
        this.env = env;
        setFocusable(true);
    }

    /** Top of the row drawn at place i (0 = the first visible row). */
    static float rowTop(int i) {
        return TOP + i * (ROW_H + GAP);
    }

    @Override
    protected void onDraw(Canvas c) {
        s = getWidth() / 1920f;
        rtl = getContext().getResources().getConfiguration().getLayoutDirection() == LAYOUT_DIRECTION_RTL;
        fill.setColor(BACKGROUND);
        c.drawRect(0, 0, getWidth(), getHeight(), fill);
        int save = c.save();
        if (rtl) c.scale(-1f, 1f, getWidth() / 2f, 0f);          // the page mirrors (upright() turns texts back)
        drawPage(c);
        c.restoreToCount(save);
    }

    private void drawPage(Canvas c) {
        boolean pick = screen.mode() == KeyScreenMode.PICK;
        String title = pick ? env.keyName(screen.target()) : env.text(KeyText.TITLE);
        drawLabel(c, title, LEFT, 150, Theme.Text.HEADLINE, TITLE);
        if (pick) drawLabel(c, env.text(KeyText.PICK), LEFT, 205, Theme.Text.BODY, BODY);
        if (screen.mode() == KeyScreenMode.CAPTURE) drawCapture(c);
        else drawRows(c, screen.rows());
        if (screen.note() == KeyNote.SAVED) drawSaved(c);
    }

    private void drawRows(Canvas c, List<KeyRow> rows) {
        int focus = screen.focus();
        if (focus < first) first = focus;
        if (focus >= first + VISIBLE) first = focus - VISIBLE + 1;
        first = Math.max(0, Math.min(first, Math.max(0, rows.size() - VISIBLE)));
        for (int i = first; i < rows.size() && i <= first + VISIBLE; i++) {
            drawRow(c, rows.get(i), i == focus, rowTop(i - first));
        }
        if (first + VISIBLE < rows.size()) fade(c, rowTop(VISIBLE));
        if (screen.mode() == KeyScreenMode.LIST && rows.size() == 1) {
            drawLabel(c, env.text(KeyText.EMPTY), SLOT, rowTop(1) + 60, Theme.Text.BODY, MUTED);
        }
    }

    private void drawRow(Canvas c, KeyRow r, boolean focused, float y) {
        box.set(LEFT * s, y * s, (LEFT + ROW_W) * s, (y + ROW_H) * s);
        fill.setColor(focused ? FOCUS : ROW);
        c.drawRoundRect(box, RADIUS * s, RADIUS * s, fill);
        int ink = focused ? ON_FOCUS : TITLE;
        float mid = y + ROW_H / 2, base = mid + 12, right = END;
        switch (r.kind) {
            case ASSIGN: mark(c, KeyIcons.ADD, mid, ink); break;
            case RESET_ALL: mark(c, KeyIcons.RESTORE, mid, ink); break;
            case BINDING: mark(c, KeyRules.remote(r.code) ? KeyIcons.REMOTE : KeyIcons.KEYBOARD, mid, ink); break;
            case AS_BEFORE: tile(c, KeyIcons.RESTORE, SLOT, mid - ICON / 2, ICON, focused); break;
            default: target(c, r.pkg, SLOT, mid - ICON / 2, ICON, focused);
        }
        if (r.kind == KeyRowKind.AS_BEFORE || r.kind == KeyRowKind.ACTION || r.kind == KeyRowKind.APP) {
            int radio = r.checked ? KeyIcons.RADIO_ON : KeyIcons.RADIO_OFF;
            int tint = focused ? ON_FOCUS : r.checked ? ACCENT : TITLE;
            vector(c, radio, right - END_MARK, mid - END_MARK / 2, END_MARK, tint);
            right -= END_MARK + 24;
        } else if (r.kind == KeyRowKind.BINDING) {
            vector(c, KeyIcons.CHEVRON, right - MARK, mid - MARK / 2, MARK, focused ? ON_FOCUS : MUTED);
            right -= MARK + 16;
        }
        float valueW = 0;
        if (r.value != null) {
            String v = fit(r.value, 380, Theme.Text.VALUE);
            float w = width(v, Theme.Text.VALUE);
            drawLabel(c, v, right - w, base - 1, Theme.Text.VALUE, focused ? ON_FOCUS : BODY);
            target(c, r.pkg, right - w - 16 - VALUE_ICON, mid - VALUE_ICON / 2, VALUE_ICON, focused);
            valueW = w + 16 + VALUE_ICON + 32;
        }
        drawLabel(c, fit(r.label, right - valueW - TEXT, Theme.Text.LABEL_KEYS), TEXT, base, Theme.Text.LABEL_KEYS, ink);
    }

    /** The background over the row below the last visible one: see-through at its top, solid FADE lower. */
    private void fade(Canvas c, float y) {
        int clear = BACKGROUND & 0xFFFFFF;
        fill.setShader(new LinearGradient(0, y * s, 0, (y + FADE) * s, clear, BACKGROUND, Shader.TileMode.CLAMP));
        c.drawRect(LEFT * s - 1, y * s, (LEFT + ROW_W) * s + 1, (y + FADE) * s, fill);
        fill.setShader(null);
        fill.setColor(BACKGROUND);
        c.drawRect(LEFT * s - 1, (y + FADE) * s, (LEFT + ROW_W) * s + 1, getHeight(), fill);
    }

    private void drawCapture(Canvas c) {
        remote(c, 960, 430);
        center(c, env.text(KeyText.PRESS), 760, Theme.Text.HEADLINE, TITLE);   // the capture page's own title
        center(c, env.text(KeyText.LEAVE), 822, Theme.Text.HINT, MUTED);
        if (screen.note() == KeyNote.FIXED) {
            String m = env.text(KeyText.FIXED);
            float icon = 36, w = 40 + icon + 14 + width(m, Theme.Text.BODY_STRONG) + 44;
            float x = 960 - w / 2;
            box.set(x * s, 880 * s, (x + w) * s, 960 * s);
            fill.setColor(Palette.alpha(WARN, Theme.Alpha.TINT_KEYS));
            c.drawRoundRect(box, Theme.Radius.PANEL_KEYS_CAPTURE * s, Theme.Radius.PANEL_KEYS_CAPTURE * s, fill);
            vector(c, KeyIcons.WARNING, x + 40, 920 - icon / 2, icon, WARN);
            drawLabel(c, m, x + 40 + icon + 14, 932, Theme.Text.BODY_STRONG, WARN);
        }
    }

    /** A remote seen from the front: body, the round D-pad with OK, a few keys, one app key glowing. */
    private void remote(Canvas c, float cx, float cy) {
        box.set((cx - 70) * s, (cy - 200) * s, (cx + 70) * s, (cy + 200) * s);
        fill.setShader(new LinearGradient(0, (cy - 200) * s, 0, (cy + 200) * s, 0xFF343C49, 0xFF222831, // theme: the remote illustration
                Shader.TileMode.CLAMP));
        c.drawRoundRect(box, Theme.Radius.ART_KEYS * s, Theme.Radius.ART_KEYS * s, fill);
        fill.setShader(null);
        fill.setColor(0xFF3A4350); // theme: the remote illustration
        c.drawCircle(cx * s, (cy - 90) * s, 46 * s, fill);
        fill.setColor(0xFF262C35); // theme: the remote illustration
        c.drawCircle(cx * s, (cy - 90) * s, 20 * s, fill);
        fill.setColor(0xFF3A4350); // theme: the remote illustration
        for (int row = 0; row < 2; row++) {
            for (int col = -1; col <= 1; col += 2) c.drawCircle((cx + col * 32) * s, (cy + row * 54) * s, 15 * s, fill);
        }
        c.drawCircle((cx + 32) * s, (cy + 120) * s, 15 * s, fill);
        for (int ring = 3; ring >= 1; ring--) {
            fill.setColor(((0x30 / ring) << 24) | (ACCENT & 0xFFFFFF));
            c.drawCircle((cx - 32) * s, (cy + 120) * s, (17 + ring * 7) * s, fill);
        }
        fill.setColor(ACCENT);
        c.drawCircle((cx - 32) * s, (cy + 120) * s, 17 * s, fill);
    }

    private void drawSaved(Canvas c) {
        String m = env.text(KeyText.SAVED);
        float icon = 36, w = 28 + icon + 14 + width(m, Theme.Text.BODY_STRONG) + 32;
        box.set(LEFT * s, 960 * s, (LEFT + w) * s, 1024 * s);
        fill.setColor(Theme.Color.GOOD_BG_1X);
        c.drawRoundRect(box, Theme.Radius.PANEL_KEYS_SAVED * s, Theme.Radius.PANEL_KEYS_SAVED * s, fill);
        vector(c, KeyIcons.DONE, LEFT + 28, 992 - icon / 2, icon, GOOD);
        drawLabel(c, m, LEFT + 28 + icon + 14, 1003, Theme.Text.BODY_STRONG, GOOD);
    }

    /** A MARK in the start slot. */
    private void mark(Canvas c, int icon, float mid, int color) {
        vector(c, icon, SLOT + (ICON - MARK) / 2, mid - MARK / 2, MARK, color);
    }

    /** What a key is given: the app's own icon, or the action's icon on a tile. */
    private void target(Canvas c, String value, float x, float y, float size, boolean focused) {
        if (value == null) return;
        if (KeyActions.isAction(value)) {
            tile(c, KeyIcons.action(value), x, y, size, focused);
            return;
        }
        Drawable d = apps.get(value);
        if (d == null && !apps.containsKey(value)) {
            d = KeyApps.icon(getContext(), value);
            apps.put(value, d);
        }
        if (d == null) return;
        Drawable icon = d;
        upright(c, x * s, size * s, () -> {
            icon.setBounds(Math.round(x * s), Math.round(y * s), Math.round((x + size) * s), Math.round((y + size) * s));
            icon.draw(c);
        });
    }

    /** A rounded tile the size of an app icon with a Lumen icon in it (actions, As before). */
    private void tile(Canvas c, int icon, float x, float y, float size, boolean focused) {
        box.set(x * s, y * s, (x + size) * s, (y + size) * s);
        fill.setColor(focused ? TILE_FOCUSED : TILE);
        c.drawRoundRect(box, size / 4 * s, size / 4 * s, fill);
        float in = Math.round(size * 0.7f);
        vector(c, icon, x + (size - in) / 2, y + (size - in) / 2, in, focused ? ON_FOCUS : TITLE);
    }

    /** A Lumen vector icon in one colour. */
    private void vector(Canvas c, int icon, float x, float y, float size, int color) {
        if (icon == 0) return;
        Drawable d = vectors.get(icon);
        if (d == null) {
            d = getContext().getDrawable(icon).mutate();
            vectors.put(icon, d);
        }
        d.setTint(color);
        Drawable v = d;
        Runnable r = () -> {
            v.setBounds(Math.round(x * s), Math.round(y * s), Math.round((x + size) * s), Math.round((y + size) * s));
            v.draw(c);
        };
        if (icon == KeyIcons.CHEVRON) r.run();                  // the chevron points the reading way: it mirrors
        else upright(c, x * s, size * s, r);
    }

    private void drawLabel(Canvas c, String t, float x, float y, TextStyle st, int color) {
        paint(st, color);
        upright(c, x * s, text.measureText(t), () -> c.drawText(t, x * s, y * s, text));
    }

    private void center(Canvas c, String t, float y, TextStyle st, int color) {
        paint(st, color);
        float w = text.measureText(t);
        upright(c, 960 * s - w / 2, w, () -> c.drawText(t, 960 * s - w / 2, y * s, text));
    }

    /**
     * Draws a text or an icon the box [left, left + width] holds the right way round on the mirrored page: flipped
     * back about its own centre, so it lands in the mirrored place unmirrored. Left to right it draws as it is.
     */
    private void upright(Canvas c, float left, float width, Runnable r) {
        if (!rtl) {
            r.run();
            return;
        }
        int save = c.save();
        c.scale(-1f, 1f, left + width / 2f, 0f);
        r.run();
        c.restoreToCount(save);
    }

    private float width(String t, TextStyle st) {
        paint(st, 0);
        return text.measureText(t) / s;
    }

    /** The text cut with an ellipsis to fit max grid units. */
    private String fit(String t, float max, TextStyle st) {
        if (width(t, st) <= max) return t;
        String e = "\u2026";
        int n = t.length();
        while (n > 0 && width(t.substring(0, n) + e, st) > max) n--;
        return t.substring(0, n) + e;
    }

    private void paint(TextStyle st, int color) {
        text.setTextSize(st.size * s);
        text.setColor(color);
        text.setTypeface(Inter.of(getContext(), st.weight, st.size));
    }
}
