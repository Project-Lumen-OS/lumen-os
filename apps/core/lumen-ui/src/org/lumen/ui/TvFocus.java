// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.provider.Settings;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.ThemeDimen;
import org.lumen.ui.theme.Ui;

/**
 * The D-pad focus look of every Lumen TV app (module lumen-ui; it replaced six copies in LumenInstaller, LumenFlasher,
 * LumenDsuInstall, LumenEyeGuard, LumenProjector and LumenTvInput): the focused button is an accent fill with a white
 * outline, white text and a 1.04 scale; the others are a muted dark pill with grey text and no outline. Dialogs and
 * short notices get a dark card with light text as well. Every colour is set here, none comes from the theme: the
 * DeviceDefault dialog buttons and the system text toast of our images drew a light (cyan) fill with white text,
 * unreadable (X50 t13 live). The colours are {@link Theme.Color}, the sizes theme design px ({@link Ui#px}), the face
 * is {@link Inter}.
 */
public final class TvFocus {
    public static final int ACCENT = Theme.Color.LUMEN_BLUE, ACCENT_PRESSED = Theme.Color.LUMEN_BLUE_PRESSED,
            IDLE = Theme.Color.IDLE, IDLE_TEXT = Theme.Color.IDLE_TEXT, OFF = Theme.Color.OFF,
            OFF_TEXT = Theme.Color.OFF_TEXT, PANEL = Theme.Color.PANEL_1X, TITLE = Theme.Color.TITLE_1X,
            BODY = Theme.Color.BODY_1X;
    public static final float SCALE = Theme.Focus.TV_BUTTON;

    private TvFocus() {}

    /** Styles one button: focused = accent + white outline + scale, unfocused = muted, disabled = darker still. */
    public static void button(Button b) {
        int r = px(b, Theme.Radius.BUTTON_TV), w = px(b, Theme.Stroke.W4);
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[] { -android.R.attr.state_enabled }, pill(OFF, r, 0));
        bg.addState(new int[] { android.R.attr.state_pressed }, pill(ACCENT_PRESSED, r, w));
        bg.addState(new int[] { android.R.attr.state_focused }, pill(ACCENT, r, w));
        bg.addState(new int[0], pill(IDLE, r, 0));
        b.setBackground(bg);
        b.setTextColor(new ColorStateList(
                new int[][] { { -android.R.attr.state_enabled }, { android.R.attr.state_focused }, { android.R.attr.state_pressed }, {} },
                new int[] { OFF_TEXT, Theme.Color.WHITE, Theme.Color.WHITE, IDLE_TEXT }));
        b.setTypeface(Inter.of(b.getContext(), Theme.Weight.MEDIUM, Inter.OPSZ_MAX)); // theme: sized by the caller, 30 design px and up
        b.setAllCaps(false);
        b.setStateListAnimator(null);
        b.setFocusable(true);
        b.setOnFocusChangeListener((v, has) -> scale(v, has));
        scale(b, b.isFocused());
        unclip(b);
    }

    /**
     * A button on a full-screen safety cover or notice (LumenEyeGuard): the {@link #button} look, focusable in touch mode
     * as well (the cover must hold the D-pad focus however its window starts), 24 dp side padding, 48 dp high.
     */
    public static void coverButton(Button b) {
        button(b);
        b.setFocusableInTouchMode(true);
        b.setPadding(px(b, Theme.Space.BUTTON_PAD_H_TV), 0, px(b, Theme.Space.BUTTON_PAD_H_TV), 0);
        b.setMinHeight(px(b, Theme.Size.PAGE_BUTTON_H_COVER));
        b.setMinimumHeight(px(b, Theme.Size.PAGE_BUTTON_H_COVER));
    }

    /**
     * The 1.04 scale draws a focused button past its own box, so its parent and grandparent must not clip it (t14 live:
     * the eye-protection cover button lost its left edge to the card's padding clip). Done once the button is in a
     * window, when both exist; a scroll container keeps its clip (its content must stay inside the viewport).
     */
    public static void unclip(View b) {
        Runnable r = () -> {
            android.view.ViewParent p = b.getParent();
            for (int i = 0; i < 2 && p instanceof android.view.ViewGroup; i++, p = p.getParent()) {
                android.view.ViewGroup g = (android.view.ViewGroup) p;
                if (g instanceof android.widget.ScrollView || g instanceof android.widget.HorizontalScrollView
                        || g instanceof android.widget.AbsListView) break;
                g.setClipToPadding(false);
                g.setClipChildren(false);
            }
        };
        if (b.isAttachedToWindow()) {
            r.run();
            return;
        }
        b.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {
                v.removeOnAttachStateChangeListener(this);
                r.run();
            }

            @Override public void onViewDetachedFromWindow(View v) {}
        });
    }

    /**
     * A shown dialog (call from its OnShowListener): dark card, light title and message, TvFocus buttons with a gap so a
     * scaled one never overlaps.
     */
    public static void dialog(AlertDialog d) {
        android.view.Window w = d.getWindow();
        View any = d.getButton(AlertDialog.BUTTON_POSITIVE);
        if (w != null && any != null) w.setBackgroundDrawable(card(PANEL, px(any, Theme.Radius.PANEL_TV_DIALOG), 0, 0));
        TextView msg = d.findViewById(android.R.id.message);
        if (msg != null) msg.setTextColor(BODY);
        int titleId = d.getContext().getResources().getIdentifier("alertTitle", "id", "android");
        TextView title = titleId == 0 ? null : d.findViewById(titleId);
        if (title != null) title.setTextColor(TITLE);
        for (int which : new int[] { AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL, AlertDialog.BUTTON_POSITIVE }) {
            Button b = d.getButton(which);
            if (b == null || b.getVisibility() != View.VISIBLE) continue;
            button(b);
            b.setPadding(px(b, Theme.Space.BUTTON_PAD_H), 0, px(b, Theme.Space.BUTTON_PAD_H), 0);
            b.setMinHeight(px(b, Theme.Size.PAGE_BUTTON_H));
            b.setMinimumHeight(px(b, Theme.Size.PAGE_BUTTON_H));
            ViewGroup.LayoutParams lp = b.getLayoutParams();
            if (lp instanceof ViewGroup.MarginLayoutParams) {
                ViewGroup.MarginLayoutParams m = (ViewGroup.MarginLayoutParams) lp;
                m.setMargins(px(b, Theme.Space.ITEM_GAP), px(b, Theme.Space.SECTION_GAP), px(b, Theme.Space.ITEM_GAP),
                        px(b, Theme.Space.SECTION_GAP));
                b.setLayoutParams(m);
            }
        }
    }

    static final String TAG = "LumenToast";
    /** The notice on screen: a newer one replaces it, as the stock tips do (the system would queue it behind). */
    private static Toast shown;

    /**
     * A short notice at the bottom, a dark pill with white text drawn by this app, the one notice of every Lumen app. Any
     * thread. Give it the screen it belongs to ({@code c}): an app that may not draw overlays shows its own pill only from a
     * screen that is in front, from anywhere else the system shows the words in its own look ({@link ToastRule}).
     */
    public static void toast(Context c, CharSequence text, boolean longer) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            new Handler(Looper.getMainLooper()).post(() -> toast(c, text, longer));
            return;
        }
        Context app = c.getApplicationContext();
        if (shown != null) shown.cancel();
        shown = null;
        ToastCard.hide();
        boolean front = c instanceof Activity && ((Activity) c).hasWindowFocus();
        ToastRule.Way way = ToastRule.way(Process.myUid(), Settings.canDrawOverlays(app), front);
        if (way == ToastRule.Way.CARD) {
            TextView card = notice(app, text);
            if (ToastCard.show(app, card, px(card, Theme.Space.EDGE), ToastRule.ms(longer))) {
                card.announceForAccessibility(text);                    // the system does this for a toast
                Log.i(TAG, "card " + (longer ? "long" : "short"));
                return;
            }
            way = ToastRule.way(Process.myUid(), false, front);
        }
        int time = longer ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT;
        if (way == ToastRule.Way.TEXT) {
            shown = Toast.makeText(app, text, time);
        } else {
            TextView t = notice(app, text);
            shown = new Toast(app);
            shown.setView(t);
            shown.setDuration(time);
            shown.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, 0, px(t, Theme.Space.EDGE));
        }
        shown.show();
        Log.i(TAG, way.name().toLowerCase(Locale.ROOT) + (longer ? " long" : " short"));
    }

    /** The notice's card: a dark pill with white text, the same in the toast and in the overlay window. */
    private static TextView notice(Context app, CharSequence text) {
        TextView t = new TextView(app);
        t.setText(text);
        t.setTextColor(Theme.Color.WHITE);
        // in sp (Ui.sp): the notice follows the user's text size, as it did before the theme
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, Ui.sp(app, Theme.Text.BODY_STRONG.size));
        t.setTypeface(Ui.font(app, Theme.Text.BODY_STRONG));
        int h = px(t, Theme.Space.CARD_PAD_H), v = px(t, Theme.Space.CARD_PAD_V);
        t.setPadding(h, v, h, v);
        t.setBackground(card(PANEL, px(t, Theme.Radius.PANEL_TV_NOTICE), px(t, Theme.Stroke.W4), IDLE));
        return t;
    }

    public static void toast(Context c, int text, boolean longer) {
        toast(c, c.getString(text), longer);
    }

    /** A focusable panel that is not a button (a scrollable log): muted card, a white outline while focused. */
    public static void panel(View v) {
        int r = px(v, Theme.Radius.PANEL_TV_PANEL);
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[] { android.R.attr.state_focused }, card(PANEL, r, px(v, Theme.Stroke.W4), Theme.Color.WHITE));
        bg.addState(new int[0], card(PANEL, r, 0, 0));
        v.setBackground(bg);
    }

    public static void scale(View v, boolean has) {
        float s = has ? SCALE : 1f;
        v.animate().scaleX(s).scaleY(s).setDuration(Theme.Motion.MS90).start();
    }

    public static GradientDrawable pill(int color, int r, int stroke) {
        return card(color, r, stroke, Theme.Color.WHITE);
    }

    /** A rounded fill, with a white outline of stroke px when stroke > 0 (the same as {@link #pill}). */
    public static GradientDrawable card(int color, int r, int stroke) {
        return card(color, r, stroke, Theme.Color.WHITE);
    }

    public static GradientDrawable card(int color, int r, int stroke, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(r);
        if (stroke > 0) g.setStroke(stroke, strokeColor);
        return g;
    }

    /** A theme size (design px) in real px for a view's screen ({@link Ui#px}). */
    static int px(View v, @ThemeDimen float design) { return Ui.px(v.getContext(), design); }
}
