// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.TextPaint;
import android.util.Log;

import org.lumen.projector.ui.Row;
import org.lumen.projector.ui.PanelTheme;
import org.lumen.ui.Inter;
import org.lumen.ui.Palette;
import org.lumen.ui.theme.Theme.Color;
import org.lumen.ui.theme.TextStyle;

/**
 * Look of the menu: its colours (the theme's, lumen-ui Theme and
 * Palette), the Inter font (lumen-ui Inter) at its
 * optical sizes, soft text edges. Its curves are lumen-ui Curves (EASE_OUT, SPRING).
 */
final class MenuStyle {
    private static final String TAG = "LumenPanel";

    private MenuStyle() {}

    static final int SHADOW_ACCENT = Color.MENU_SHADOW_ACCENT;
    static final int BOOST_A = Color.BOOST_A, BOOST_B = Color.BOOST_B, BOOST_KNOB = Color.BOOST_KNOB,
            BOOST_TEXT = Color.BOOST_TEXT, BOOST_RING = Color.BOOST_RING;
    static final int SWITCH_ON_FOCUSED = Color.WHITE_TRACK_QPD_SWITCH_ON_FOCUSED;
    static final int KNOB_SHADOW = Color.BLACK_SHADOW_QPD;
    static final int ROW_TRACK_FOCUSED = Color.WHITE_TRACK, RAIL_CIRCLE_FOCUSED = Color.WHITE_TRACK_QPD_RAIL_CIRCLE_FOCUSED;
    /**
     * The menu's colours now (the menu follows the shared lumen-ui theme): the
     * quick menu colours of {@link Palette} (menu*: the light one is made
     * from the Sand palette), for the card, the rows of popups and lists, and the rail of All settings.
     * ACCENT is the filled focus under white text (Palette.focusFill: #3B78E7 dark, #2F62D0 light).
     */
    static int PANEL, TILE, TILE_HI, INK, MUTE, TRACK, RING, DOT_OFF, SWITCH_OFF, DIVIDER, ROW_TRACK, RAIL_CIRCLE,
            RAIL_CURRENT, ICON, FILL, SELECTED, FAINT, ACCENT, VALUE_FOCUSED, ROW_VALUE_FOCUSED;
    /** The grey of a disabled row now (MenuLayout.disabled) and the layer paint that draws a row in it. */
    static int DISABLED;
    private static Paint disabledLayer;
    private static boolean light;

    static {
        theme(false);
    }

    /** Takes the light or the dark colours; true when they changed (the views redraw). */
    static boolean theme(boolean lightNow) {
        Palette p = Palette.of(!lightNow);
        boolean changed = lightNow != light || PANEL != p.menuPanel;
        light = lightNow;
        PANEL = p.menuPanel; TILE = p.menuTile; TILE_HI = p.menuTileHi; INK = p.menuInk; MUTE = p.menuMute;
        TRACK = p.menuTrack; RING = p.menuRing; DOT_OFF = p.menuDotOff; SWITCH_OFF = p.menuSwitchOff;
        DIVIDER = p.menuDivider; ROW_TRACK = p.menuRowTrack; RAIL_CIRCLE = p.menuRailCircle;
        RAIL_CURRENT = p.menuRailCurrent; ICON = p.menuIcon; FILL = p.menuFill; SELECTED = p.menuSelected;
        FAINT = p.menuFaint; ACCENT = p.menuAccent; VALUE_FOCUSED = p.menuValueFocused;
        ROW_VALUE_FOCUSED = p.menuRowValueFocused;
        DISABLED = MenuLayout.disabled(lightNow);
        disabledLayer = Row.disabledPaint(DISABLED);
        Row.setDisabledInk(DISABLED);                       // rows that draw themselves (NATIVE) take the same grey
        return changed;
    }

    /** The layer paint of a disabled row: every text and icon of the row in {@link #DISABLED}. */
    static Paint disabledLayer() { return disabledLayer; }

    /** A text view in a text role and colour: Inter through lumen-ui, size in real px, the role's spacing. */
    static void text(android.widget.TextView t, TextStyle s, int color) {
        Context c = t.getContext();
        t.setTypeface(org.lumen.ui.theme.Ui.font(c, s));
        t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, PanelTheme.pxf(c, s.size));
        t.setTextColor(color);
        if (s.line != 0f) t.setLineSpacing(0f, s.line);
        if (s.tracking != 0f) t.setLetterSpacing(s.tracking);
    }

    /** A paint in a text role and colour: Inter through lumen-ui, the role's letter spacing. */
    static TextPaint text(Context c, TextStyle s, int color) {
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        p.setTypeface(org.lumen.ui.theme.Ui.font(c, s));
        p.setTextSize(PanelTheme.pxf(c, s.size));
        p.setColor(color);
        p.setFontFeatureSettings("'cv11', 'ss03'");
        if (s.tracking != 0f) p.setLetterSpacing(s.tracking);
        return p;
    }

    /** An existing paint in a text role: size in real px, Inter through lumen-ui. */
    static void style(Context c, Paint p, TextStyle s) {
        p.setTextSize(PanelTheme.pxf(c, s.size));
        p.setTypeface(org.lumen.ui.theme.Ui.font(c, s));
    }

    /** False while the system animations are off (developer or accessibility setting "remove animations"). */
    static boolean motion() { return android.animation.ValueAnimator.areAnimatorsEnabled(); }

    /**
     * An animated tile icon (an AnimatedVectorDrawable). At rest it draws the vector's own
     * values, which are the icon at rest; focus plays the animation. AnimatedVectorDrawable.reset() would
     * leave it on the animation's FIRST frame (the picture circles collapsed, draw-on waves hidden), so rest() swaps
     * in a fresh, never started copy instead.
     */
    static final class Icon {
        private final android.view.View owner;
        private final java.util.function.Supplier<android.graphics.drawable.Drawable> source;
        private android.graphics.drawable.Drawable d;
        private boolean started;

        Icon(android.view.View owner, int res) { this(owner, () -> owner.getContext().getDrawable(res)); }

        /** {@code source} gives a fresh copy each time, null = none. */
        Icon(android.view.View owner, java.util.function.Supplier<android.graphics.drawable.Drawable> source) {
            this.owner = owner;
            this.source = source;
            d = load();
        }

        private android.graphics.drawable.Drawable load() {
            android.graphics.drawable.Drawable x = null;
            try {
                x = source.get();
                if (x != null) x = x.mutate();
            } catch (Throwable t) {
                Log.w(TAG, "icon: " + t);
            }
            if (x != null) x.setCallback(owner);
            return x;
        }

        android.graphics.drawable.Drawable drawable() { return d; }

        boolean is(android.graphics.drawable.Drawable who) { return who != null && who == d; }

        void start() {
            if (!motion()) return;                      // animations off (accessibility): the resting icon stays
            if (d instanceof android.graphics.drawable.Animatable) {
                if (started) rest();
                ((android.graphics.drawable.Animatable) d).start();
                started = true;
            }
        }

        void rest() {
            if (!started) return;
            started = false;
            if (d instanceof android.graphics.drawable.Animatable) ((android.graphics.drawable.Animatable) d).stop();
            if (d != null) d.setCallback(null);
            android.graphics.drawable.Drawable fresh = load();
            d = fresh;
            owner.invalidate();
        }

        void release() {
            if (d != null) d.setCallback(null);
        }
    }

    /** The icon {@code res} in one colour with its middle at {@code cx}, {@code cy}; 0: none. */
    static void icon(Canvas c, Context ctx, int res, float cx, float cy, float size, int tint) { icon(c, ctx, res, cx, cy, size, tint, false); }

    /** The way back, which points the other way in a right to left language (an auto-mirrored arrow). */
    static void backArrow(Canvas c, Context ctx, float cx, float cy, float size, int tint) {
        icon(c, ctx, org.lumen.projector.R.drawable.lumen_ic_arrow_back, cx, cy, size, tint, rtl(ctx));
    }

    private static void icon(Canvas c, Context ctx, int res, float cx, float cy, float size, int tint, boolean mirrored) {
        android.graphics.drawable.Drawable d = res == 0 ? null : ctx.getDrawable(res);
        if (d == null) return;
        d = d.mutate();
        d.setLayoutDirection(mirrored ? android.view.View.LAYOUT_DIRECTION_RTL : android.view.View.LAYOUT_DIRECTION_LTR);
        icon(c, d, cx, cy, size, tint);
    }

    /** {@code d}, which nobody else draws, in one colour with its middle at {@code cx}, {@code cy}; 0: it keeps its own colours. */
    static void icon(Canvas c, android.graphics.drawable.Drawable d, float cx, float cy, float size, int tint) {
        if (tint != 0) d.setTint(tint);
        int s = Math.round(size), left = Math.round(cx - s / 2f), top = Math.round(cy - s / 2f);
        d.setBounds(left, top, left + s, top + s);
        d.draw(c);
    }


    private static final Paint MASK = new Paint(Paint.ANTI_ALIAS_FLAG);
    static {
        MASK.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN));
    }

    /**
     * One line of text in the box [x0, x0 + boxW], shifted by {@code dx} (a running title), with soft edges
     * on each side where the text is cut: the left edge once it has moved, the right edge while more
     * text follows. Text that fits is drawn plainly.
     */
    static void drawFaded(Canvas c, CharSequence t, TextPaint p, float x0, float boxW, float top, float bottom,
                          float base, float dx, float fade) {
        float tw = p.measureText(t, 0, t.length());
        boolean cutL = dx < -0.5f, cutR = dx + tw > boxW + 0.5f;
        if (!cutL && !cutR) {
            c.drawText(t, 0, t.length(), x0 + dx, base, p);
            return;
        }
        int save = c.saveLayer(x0, top, x0 + boxW, bottom, null);
        c.drawText(t, 0, t.length(), x0 + dx, base, p);
        float f = Math.min(fade / Math.max(1f, boxW), 0.45f);
        MASK.setShader(new android.graphics.LinearGradient(x0, 0, x0 + boxW, 0,
                new int[]{cutL ? 0 : 0xFF000000, 0xFF000000, 0xFF000000, cutR ? 0 : 0xFF000000}, // theme: mask
                new float[]{0f, f, 1f - f, 1f}, android.graphics.Shader.TileMode.CLAMP));
        c.drawRect(x0, top, x0 + boxW, bottom, MASK);
        MASK.setShader(null);
        c.restoreToCount(save);
    }

    /** Inside a saveLayer: fades out the {@code fade} px at the end of the box [l, r] x [top, bottom] (DST_IN): its
     *  right end, or its left end where a right to left line ends. */
    static void fadeEnd(Canvas c, float l, float top, float r, float bottom, float fade, boolean rtl) {
        float from = rtl ? Math.min(r, l + fade) : Math.max(l, r - fade);
        float to = rtl ? l : r;
        MASK.setShader(new android.graphics.LinearGradient(from, 0, to, 0, 0xFF000000, 0, // theme: mask
                android.graphics.Shader.TileMode.CLAMP));
        c.drawRect(Math.min(from, to), top, Math.max(from, to), bottom, MASK);
        MASK.setShader(null);
    }

    /**
     * True in a right to left language (ar, he). The language's direction, not a view's: the menu's root is laid out
     * left to right (its side mirrors the panes), so every view under it reports LTR (the All settings rail row too).
     */
    static boolean rtl(Context c) {
        return c.getResources().getConfiguration().getLayoutDirection() == android.view.View.LAYOUT_DIRECTION_RTL;
    }

    static int lerp(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int aa = a >>> 24, ar = (a >> 16) & 0xff, ag = (a >> 8) & 0xff, ab = a & 0xff;
        int ba = b >>> 24, br = (b >> 16) & 0xff, bg = (b >> 8) & 0xff, bb = b & 0xff;
        return (Math.round(aa + (ba - aa) * t) << 24) | (Math.round(ar + (br - ar) * t) << 16)
                | (Math.round(ag + (bg - ag) * t) << 8) | Math.round(ab + (bb - ab) * t);
    }
}
