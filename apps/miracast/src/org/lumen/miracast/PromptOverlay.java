// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.miracast;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.ui.LumenTheme;
import org.lumen.ui.theme.Overlays;
import org.lumen.ui.theme.TextStyle;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

/**
 * The small card in the corner: "X wants to show its screen" with Allow / Decline, or the PIN to type
 * on the phone. An overlay window of the theme (Overlays.panel while it asks, Overlays.passive for the PIN and a
 * note: never dimmed; SYSTEM_ALERT_WINDOW is granted to the platform-signed app), so it shows over any app without
 * taking the screen. The dark card of the quick menu, sizes in design px. Main thread only.
 */
final class PromptOverlay {
    private static final TextStyle TITLE = Theme.Text.TITLE_CAST_PROMPT,
            HINT = Theme.Text.HINT,
            LINE = Theme.Text.HINT,
            PIN = Theme.Text.DISPLAY_CAST_PIN,
            BUTTON = Theme.Text.BUTTON_CAST_PROMPT;
    /** Geometry (design px): the card's narrowest width, its text column, a button's narrowest width. */
    private static final int CARD_MIN_W = 720, TEXT_MAX_W = 920, BUTTON_MIN_W = 240;

    interface Answer {
        void onAnswer(boolean allow);
    }

    static final long ASK_TIMEOUT_MS = 30_000;
    static final long PIN_TIMEOUT_MS = 90_000;

    private final Context ctx;
    private final WindowManager wm;
    private final Handler main = new Handler(Looper.getMainLooper());
    private View shown;
    private Answer pending;
    private String lastHow = "";

    PromptOverlay(Context ctx) {
        this.ctx = ctx;
        this.wm = ctx.getSystemService(WindowManager.class);
    }

    boolean asking() {
        return pending != null;
    }

    /** How the last question ended: button, back, timeout, replaced (for the diagnostics). */
    String lastHow() {
        return lastHow;
    }

    void ask(String who, Answer answer) {
        hide();
        pending = answer;
        LinearLayout card = card();
        card.addView(text(ctx.getString(R.string.prompt_title, who), TITLE));
        card.addView(text(ctx.getString(R.string.prompt_hint), HINT));
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, Ui.px(ctx, Theme.Space.ROW_PAD_V_CAST), 0, 0);
        Button allow = button(R.string.prompt_allow, true);
        Button decline = button(R.string.prompt_decline, false);
        row.addView(allow);
        View gap = new View(ctx);
        row.addView(gap, new LinearLayout.LayoutParams(Ui.px(ctx, Theme.Space.ITEM_GAP_CAST_ASK), 1));
        row.addView(decline);
        card.addView(row);
        card.setOnKeyListener((v, code, e) -> {
            if (code == KeyEvent.KEYCODE_BACK && e.getAction() == KeyEvent.ACTION_UP) {
                finish(false, "back");
                return true;
            }
            return false;
        });
        allow.setOnClickListener(v -> finish(true, "button"));
        decline.setOnClickListener(v -> finish(false, "button"));
        decline.setOnKeyListener((v, code, e) -> {
            if (code == KeyEvent.KEYCODE_BACK) {
                if (e.getAction() == KeyEvent.ACTION_UP) finish(false, "back");
                return true;
            }
            return false;
        });
        allow.setOnKeyListener((v, code, e) -> {
            if (code == KeyEvent.KEYCODE_BACK) {
                if (e.getAction() == KeyEvent.ACTION_UP) finish(false, "back");
                return true;
            }
            return false;
        });
        show(card, true);
        if (shown == null) {
            // the card could not be shown: answer now instead of leaving the sender waiting
            finish(false, "card not shown");
            return;
        }
        allow.requestFocus();
        main.postDelayed(timeout, ASK_TIMEOUT_MS);
    }

    void showPin(String who, String pin) {
        hide();
        LinearLayout card = card();
        card.addView(text(ctx.getString(R.string.pin_title, who), LINE));
        TextView digits = text(spaced(pin), PIN);
        digits.setTextDirection(View.TEXT_DIRECTION_LTR);      // the groups keep their order in a right to left language
        digits.setLetterSpacing(0.08f);
        card.addView(digits);
        show(card, false);
        main.postDelayed(this::hide, PIN_TIMEOUT_MS);
    }

    /** A short note in the corner (for example after the session ended), gone after a few seconds. */
    void toast(String msg) {
        if (pending != null) return;
        hide();
        LinearLayout card = card();
        card.addView(text(msg, LINE));
        show(card, false);
        main.postDelayed(this::hide, 4000);
    }

    void hide() {
        main.removeCallbacksAndMessages(null);
        if (shown != null) {
            if (shown.getParent() != null) {
                try {
                    wm.removeViewImmediate(shown);
                } catch (IllegalArgumentException ignored) {
                    // already gone
                }
            }
            shown = null;
        }
        Answer a = pending;
        pending = null;
        if (a != null) {
            lastHow = "replaced";
            a.onAnswer(false);
        }
    }

    private final Runnable timeout = () -> finish(false, "no answer in " + ASK_TIMEOUT_MS / 1000 + " s");

    private void finish(boolean allow, String how) {
        Answer a = pending;
        pending = null;
        lastHow = how;
        hide();
        if (a != null) a.onAnswer(allow);
    }

    private void show(View v, boolean focusable) {
        int w = ViewGroup.LayoutParams.WRAP_CONTENT, flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;
        WindowManager.LayoutParams lp = focusable ? Overlays.panel(w, w, flags) : Overlays.passive(ctx, w, w, flags);
        lp.gravity = Gravity.BOTTOM | Gravity.END;
        lp.x = Ui.px(ctx, Theme.Space.EDGE_CAST);
        lp.y = Ui.px(ctx, Theme.Space.EDGE_CAST);
        lp.setTitle("LumenMiracastPrompt");
        try {
            wm.addView(v, lp);
            shown = v;
        } catch (RuntimeException e) {
            android.util.Log.w("LumenMiracast", "overlay: " + e);
            shown = null;
        }
    }

    private LinearLayout card() {
        LinearLayout l = new LinearLayout(ctx);
        l.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.px(ctx, Theme.Space.CARD_PAD_H_CAST_CARD_A);
        l.setPadding(p, p, p, p);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(LumenTheme.DARK.menuPanel);
        bg.setCornerRadius(Ui.pxf(ctx, Theme.Radius.CARD_CAST));
        bg.setStroke(Ui.px(ctx, Theme.Stroke.W2), Theme.Color.WHITE_HAIRLINE_CAST);
        l.setBackground(bg);
        l.setMinimumWidth(Ui.px(ctx, CARD_MIN_W));
        l.setFocusable(false);
        return l;
    }

    /** A text of the card: a bold one white, the others white at 80 %. */
    private TextView text(String s, TextStyle style) {
        TextView t = new TextView(ctx);
        t.setText(s);
        Ui.textSp(t, style, style == TITLE || style == PIN ? Theme.Color.WHITE : Theme.Color.WHITE_MUTED_CAST);
        t.setMaxWidth(Ui.px(ctx, TEXT_MAX_W));
        return t;
    }

    private Button button(int label, boolean primary) {
        Button b = new Button(ctx);
        b.setText(label);
        b.setAllCaps(false);
        Ui.textSp(b, BUTTON, Theme.Color.WHITE);
        b.setFocusable(true);
        b.setFocusableInTouchMode(true);
        b.setMinWidth(Ui.px(ctx, BUTTON_MIN_W));
        // the focused pill of a dark panel (Palette pfocus / onPfocus), a white glass pill otherwise
        b.setTextColor(new ColorStateList(new int[][] {{android.R.attr.state_focused}, {}},
                new int[] {LumenTheme.DARK.onPfocus, Theme.Color.WHITE}));
        StateListDrawable sl = new StateListDrawable();
        GradientDrawable on = new GradientDrawable();
        on.setColor(LumenTheme.DARK.pfocus);
        on.setCornerRadius(Ui.pxf(ctx, Theme.Radius.BUTTON_CAST));
        GradientDrawable off = new GradientDrawable();
        off.setColor(primary ? Theme.Color.WHITE_TINT_CAST : Theme.Color.WHITE_TINT);
        off.setCornerRadius(Ui.pxf(ctx, Theme.Radius.BUTTON_CAST));
        sl.addState(new int[] {android.R.attr.state_focused}, on);
        sl.addState(new int[] {}, off);
        b.setBackground(sl);
        b.setDefaultFocusHighlightEnabled(false);
        return b;
    }

    private static String spaced(String pin) {
        if (pin == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < pin.length(); i++) {
            if (i > 0 && i % 4 == 0) sb.append(' ');
            sb.append(pin.charAt(i));
        }
        return sb.toString();
    }
}
