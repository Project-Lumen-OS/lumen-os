// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.util.Log;
import android.util.SparseArray;

import org.lumen.projector.ui.Row;
import org.lumen.projector.ui.Theme;
import org.lumen.ui.Inter;
import org.lumen.ui.Palette;
import org.lumen.ui.theme.Theme.Color;
import org.lumen.ui.theme.Theme.Weight;

/**
 * Look of the quick panel layout D (prototype qp_design/proto_d3.py): its colours (the theme's, lumen-ui Theme and
 * Palette), the Inter font (assets/fonts/InterVariable.ttf, SIL OFL, licence in assets/fonts/OFL-Inter.txt) at the
 * prototype's optical sizes, soft text edges. Its curves are lumen-ui Curves (EASE_OUT, SPRING).
 */
final class QpdStyle {
    private static final String TAG = "Z9xPanel";

    private QpdStyle() {}

    static final int SHADOW_ACCENT = Color.MENU_SHADOW_ACCENT;
    static final int BOOST_A = Color.BOOST_A, BOOST_B = Color.BOOST_B, BOOST_KNOB = Color.BOOST_KNOB,
            BOOST_TEXT = Color.BOOST_TEXT, BOOST_RING = Color.BOOST_RING;
    static final int SWITCH_ON_FOCUSED = Color.WHITE_A95;
    static final int KNOB_SHADOW = Color.BLACK_A30;
    static final int ROW_TRACK_FOCUSED = Color.WHITE_A30, RAIL_CIRCLE_FOCUSED = Color.WHITE_A20;
    /**
     * The menu's colours now (2026-11-18: the menu follows the theme button, the shared lumen-ui theme): the
     * quick menu colours of {@link Palette} (menu*: the dark one is the approved layout D look, the light one is made
     * from the Sand palette). Popup and list rows (prototype .po / .r / .dot / .tg / .ln), All settings rail (.it).
     * ACCENT is the filled focus under white text (Palette.focusFill: #3B78E7 dark, #2F62D0 light).
     */
    static int PANEL, TILE, TILE_HI, INK, MUTE, TRACK, RING, DOT_OFF, SWITCH_OFF, DIVIDER, ROW_TRACK, RAIL_CIRCLE,
            RAIL_CURRENT, ICON, FILL, SELECTED, FAINT, ACCENT, VALUE_FOCUSED, ROW_VALUE_FOCUSED;
    /** The grey of a disabled row now (QpdLayout.disabled) and the layer paint that draws a row in it. */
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
        DISABLED = QpdLayout.disabled(lightNow);
        disabledLayer = Row.disabledPaint(DISABLED);
        Row.setDisabledInk(DISABLED);                       // rows that draw themselves (NATIVE) take the same grey
        return changed;
    }

    /** The layer paint of a disabled row: every text and icon of the row in {@link #DISABLED}. */
    static Paint disabledLayer() { return disabledLayer; }

    static boolean light() { return light; }

    private static final SparseArray<Typeface> FACES = new SparseArray<>();

    /** Inter at a weight (100..900), optical size 14 (body text); the system font when the asset cannot be read. */
    static Typeface inter(Context c, int weight) {
        return inter(c, weight, weight <= Weight.LIGHT ? Inter.OPSZ_MAX : Inter.OPSZ_MIN);
    }

    /**
     * Inter at a weight and an optical size (the browser's font-optical-sizing: auto gives the text size in px,
     * 14..32): the prototype's glyph widths.
     */
    static Typeface inter(Context c, int weight, int opsz) {
        int o = Math.max(Inter.OPSZ_MIN, Math.min(Inter.OPSZ_MAX, opsz));
        int key = weight * 100 + o;
        synchronized (FACES) {
            Typeface t = FACES.get(key);
            if (t != null) return t;
            try {
                t = new Typeface.Builder(c.getAssets(), Inter.ASSET)
                        .setFontVariationSettings("'wght' " + weight + ", 'opsz' " + o)
                        .setWeight(Math.max(1, Math.min(1000, weight))).build();
            } catch (Throwable e) {
                Log.w(TAG, "Inter: " + e);
            }
            if (t == null) t = Inter.fallback(weight);
            FACES.put(key, t);
            return t;
        }
    }

    static TextPaint text(Context c, float designSize, int weight, int color) {
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        p.setTypeface(inter(c, weight, weight <= Weight.LIGHT ? Inter.OPSZ_MAX : Math.round(designSize)));
        p.setTextSize(Theme.pxf(c, designSize));
        p.setColor(color);
        p.setFontFeatureSettings("'cv11', 'ss03'");
        return p;
    }

    /**
     * An animated tile icon (AnimatedVectorDrawable from tools/qpd_icons.py). At rest it draws the vector's own
     * values, which are the prototype's resting icon; focus plays the animation. AnimatedVectorDrawable.reset() would
     * leave it on the animation's FIRST frame (the picture circles collapsed, draw-on waves hidden), so rest() swaps
     * in a fresh, never started copy instead.
     */
    /** False while the system animations are off (developer or accessibility setting "remove animations"). */
    static boolean motion() { return android.animation.ValueAnimator.areAnimatorsEnabled(); }

    static final class Icon {
        private final android.view.View owner;
        private final int res;
        private android.graphics.drawable.Drawable d;
        private boolean started;

        Icon(android.view.View owner, int res) {
            this.owner = owner;
            this.res = res;
            d = load();
        }

        private android.graphics.drawable.Drawable load() {
            android.graphics.drawable.Drawable x = null;
            try {
                x = owner.getContext().getDrawable(res);
                if (x != null) x = x.mutate();
            } catch (Throwable t) {
                Log.w(TAG, "icon " + res + ": " + t);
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

    private static final Paint MASK = new Paint(Paint.ANTI_ALIAS_FLAG);
    static {
        MASK.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN));
    }

    /**
     * One line of text in the box [x0, x0 + boxW], shifted by {@code dx} (a running title), with soft edges
     * (prototype mask) on each side where the text is cut: the left edge once it has moved, the right edge while more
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

    /** Inside a saveLayer: fades out the right {@code fade} px of the box [l, r] x [top, bottom] (DST_IN). */
    static void fadeEnd(Canvas c, float l, float top, float r, float bottom, float fade) {
        float from = Math.max(l, r - fade);
        MASK.setShader(new android.graphics.LinearGradient(from, 0, r, 0, 0xFF000000, 0, // theme: mask
                android.graphics.Shader.TileMode.CLAMP));
        c.drawRect(from, top, r, bottom, MASK);
        MASK.setShader(null);
    }

    static int lerp(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int aa = a >>> 24, ar = (a >> 16) & 0xff, ag = (a >> 8) & 0xff, ab = a & 0xff;
        int ba = b >>> 24, br = (b >> 16) & 0xff, bg = (b >> 8) & 0xff, bb = b & 0xff;
        return (Math.round(aa + (ba - aa) * t) << 24) | (Math.round(ar + (br - ar) * t) << 16)
                | (Math.round(ag + (bg - ag) * t) << 8) | Math.round(ab + (bb - ab) * t);
    }
}
