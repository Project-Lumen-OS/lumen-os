// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.menu.FocusChart;
import org.lumen.projector.panel.FocusChartView;
import org.lumen.projector.panel.MenuController;
import org.lumen.icons.Icons;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.ui.Inter;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

/**
 * The manual focus overlay, as the stock X50 SystemUI FocusAdjust: a small bar at the bottom over the picture
 * ("◀  Manual focus  ▶"). Opened by the remote's manual focus key (the focus key held, FOCUS_MAN_NEW: stock FocusUIV2
 * AF_AK type 7 -> message 14 -> showFocusAdjust), the remote's focus left / right keys and the menu's manual focus row
 * (stock newsettings MANUAL_FOCUS -> AF_AK type 1 -> showFocusAdjust). Opening sends manualFocus(17).
 * Keys (stock newVontrolAf): LEFT held = nearer (1), RIGHT held = farther (0), the UP stops (2), so the lens moves as
 * long as the key is held; BACK (its UP) closes, any other key closes at its DOWN, the volume keys pass; the remote's
 * focus key (a global key, KeyReceiver) only closes it (closeOnFocusKey). No idle close (decision 2026-11-28,
 * a deliberate deviation from stock FocusAdjust, which hides 3 s after the last key, HIDE_MENU_DELAY_TIME 3000): no
 * timer closes it; it closes at once when it loses the front (the LumenEyeGuard cover, another app, sleep): a moving
 * lens is stopped then. A plain activity (no overlay window), so
 * the eye-protection cover always stays above it. A Lumen tool screen (GeometryActivity, org.lumen.menu.KeyTools): a quick
 * menu shown when it opens waits under it and has the keys again when it closes; the gear closes it like any other
 * key. All motor work goes through Focuser. Behind the bar the stock focus chart of the model (FocusAdjust's window
 * background cp01_focus_bk, the MIRA line's short one, and the centre dial: org.lumen.menu.FocusChart); OK shows or
 * hides it, the bar names that key, LEFT / RIGHT turn the dial's rings.
 */
public final class FocusActivity extends GeometryActivity {
    public FocusActivity() { super(GeometryOwner.Tool.FOCUS); }

    /** The overlay on screen (main thread). */
    private static FocusActivity sOpen;

    /** The icon box of the bar's arrows, in dp: the arrow fills about 0.4 of it, as tall as the 24 sp title letters. */
    private static final int ARROW_DP = 44;
    private ImageView left, right;
    private FocusChartView chart;

    /**
     * Opens the overlay (any thread) unless the eye-protection guard or an unknown activity is in front or an auto keystone
     * or a lens move has the motors (the note says so); an open
     * overlay stays as it is (stock: message 14 only when FocusAdjust is not shown). Sends manualFocus(17) before any
     * key the caller sends next. True when the overlay is (or will be) on screen.
     */
    static boolean open(Context c) {
        return open(c, false);
    }

    /**
     * overMenu: opened from the menu's manual focus row; the menu stays open under the overlay (stock consumer X50:
     * newsettings closes its menu only on commercial units) and the pill sits centred in the picture left of the menu
     * panel (stock FocusAdjust from newsettings moves its arrows 600 px in from the sides for the same reason; t14 live:
     * the centred pill ran under the panel).
     */
    static final String EXTRA_OVER_MENU = "org.lumen.x50.projector.extra.OVER_MENU";

    /**
     * From the quick menu D's manual focus row: the menu closes for the overlay (the shared menu closes for every
     * screen), and BACK brings it back on its focus page (KeyReceiver.openMenu). The pill stays centred.
     */
    static final String EXTRA_FROM_MENU = "org.lumen.x50.projector.extra.FROM_MENU";

    static boolean openFromMenu(Context c) {
        return open(c, false, true);
    }

    static boolean open(Context c, boolean overMenu) {
        return open(c, overMenu, false);
    }

    private static boolean open(Context c, boolean overMenu, boolean fromMenu) {
        String top = KeyReceiver.topPackage(c);
        if (!Menu.mayOpenOver(top)) {
            Log.i(App.TAG, "manual focus: eye protection in front (" + top + "), no overlay");
            return false;
        }
        long now = SystemClock.elapsedRealtime();
        if (isOpen() || now - sStartedAt < STARTING_MS) return true;
        if (refused(c)) return false;
        sStartedAt = now;
        Focuser.enter();
        c.startActivity(new Intent(c, FocusActivity.class).putExtra(EXTRA_OVER_MENU, overMenu)
                .putExtra(EXTRA_FROM_MENU, fromMenu)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        return true;
    }

    /** An overlay started this recently counts as open (its onResume has not run yet). */
    private static final long STARTING_MS = 1500;
    private static final long NOT_STARTING = -60_000;
    private static volatile long sStartedAt = NOT_STARTING;
    private static volatile boolean sShown;

    static boolean isOpen() {
        return sShown;
    }

    /**
     * The remote's focus key (KeyReceiver, main thread) while the overlay is on screen: stock FocusAdjust hides on the
     * focus key (2099 / 210) and consumes it, so the overlay closes and no auto focus follows (t16 sent 44 after the
     * close). True when the overlay was shown and is now closing; false = not on screen, the key is an auto focus.
     */
    static boolean closeOnFocusKey() {
        return close("focus key: manual focus overlay closed, no auto focus (stock FocusAdjust)");
    }

    /** The vendor's autofocus starts (its card event, main thread): stock FocusUIV2 closes the manual focus window. */
    static void closeForAutofocus() {
        close("autofocus started: manual focus overlay closed (stock FocusUIV2)");
    }

    private static boolean close(String why) {
        FocusActivity a = sOpen;
        if (!sShown || a == null || a.isFinishing()) return false;
        Focuser.stop();
        a.finish();
        Log.i(App.TAG, why);
        return true;
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!App.isX50()) {
            finish();
            return;
        }
        getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        FrameLayout root = new FrameLayout(this);
        // the model's stock chart (profile focus.manual chart, org.lumen.menu.FocusChart) full screen behind the bar
        String style = FocusChart.style(MenuController.profile(this));
        chart = new FocusChartView(this, FocusChart.drawn(style));
        chart.setVisibility(FocusChart.shownAtOpen(style) ? View.VISIBLE : View.GONE);
        root.addView(chart, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(Theme.Space.PAGE_PAD_H_X50_BAR / 2), dp(Theme.Space.PAGE_PAD_V_X50_BAR / 2), dp(Theme.Space.PAGE_PAD_H_X50_BAR / 2),
                dp(Theme.Space.PAGE_PAD_V_X50_BAR / 2));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(MenuActivity.PANEL);
        bg.setCornerRadius(dp(Theme.Radius.CHIP_X50_A / 2));
        bar.setBackground(bg);
        left = arrow(R.drawable.lumen_ic_key_left);
        right = arrow(R.drawable.lumen_ic_key_right);
        TextView title = new TextView(this);
        title.setText(R.string.row_manual_focus);
        title.setTextColor(Theme.Color.WHITE);
        Ui.textSp(title, Theme.Text.LABEL_X50_TAB, Theme.Color.WHITE);
        title.setPadding(dp(Theme.Space.INSET_X50_TITLE_A / 2), 0, dp(Theme.Space.INSET_X50_TITLE_A / 2), 0);
        bar.addView(left);
        bar.addView(title);
        bar.addView(right);
        TextView hint = new TextView(this);
        hint.setText(R.string.lumen_focus_chart_hint);
        hint.setTextColor(Theme.Color.WHITE_MUTED_X50_HINT);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, Ui.sp(this, Theme.Text.HINT.size));
        hint.setPadding(dp(Theme.Space.CARD_PAD_H / 2), 0, 0, 0);
        bar.addView(hint);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = dp(Theme.Space.EDGE_X50_BOTTOM / 2);
        // from the menu: centred in the picture left of the menu panel, never under it
        if (getIntent().getBooleanExtra(EXTRA_OVER_MENU, false)) lp.rightMargin = dp(MenuActivity.PANEL_DP);   // the chart stays full screen
        root.addView(bar, lp);
        setContentView(root);
    }

    @Override protected void onResume() {
        super.onResume();
        sOpen = this;
        sShown = true;
        sStartedAt = NOT_STARTING;                                   // sShown says it from now on
    }

    @Override protected void onPause() {
        Focuser.stop();
        Focuser.run("closed", this::released);
        if (sOpen == this) {
            sOpen = null;
            sShown = false;
        }
        super.onPause();
        if (!isFinishing()) finish();                                // an overlay never stays behind another window
    }

    @Override public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (!has) Focuser.stop();
    }

    /** The remote's menu key (org.lumen.menu.KeyTools): closes, as every other key (stock FocusAdjust). */
    @Override public void onMenuKey(boolean held) {
        Focuser.stop();
        finish();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
            boolean near = code == KeyEvent.KEYCODE_DPAD_LEFT;
            if (down && e.getRepeatCount() == 0) {
                Focuser.press(near ? Hal.FOCUS_NEAR : Hal.FOCUS_FAR);
                lit(near ? left : right, true);
            } else if (down) {
                Focuser.feed();
            }
            if (down && chart != null) chart.turn(near ? 1 : -1);
            if (!down) {
                Focuser.stop();                                      // any UP, also a cancelled one
                lit(near ? left : right, false);
            }
            return true;
        }
        switch (code) {
            case KeyEvent.KEYCODE_VOLUME_UP:
            case KeyEvent.KEYCODE_VOLUME_DOWN:
            case KeyEvent.KEYCODE_VOLUME_MUTE:
                return super.dispatchKeyEvent(e);
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                // OK shows or hides the chart at its first DOWN (tester 2026-11-27); a lone UP does nothing
                if (down && e.getRepeatCount() == 0 && chart != null) {
                    chart.setVisibility(chart.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
                }
                return true;
            case KeyEvent.KEYCODE_BACK:
                if (!down) {
                    finish();                                        // stock: BACK closes at its UP
                    if (getIntent().getBooleanExtra(EXTRA_FROM_MENU, false)) {
                        KeyReceiver.openMenu(getApplicationContext(), MenuRow.MANUAL_FOCUS);
                    }
                }
                return true;
            case KeyEvent.KEYCODE_UNKNOWN:
                // a scancode no layout maps (a remote's low battery report was one): stock never delivers keyCode 0 to
                // a window (the stock window policy drops it), so it closes nothing here either
                return true;
            default:
                if (down) {
                    Focuser.stop();
                    finish();                                        // stock: any other key closes
                }
                return true;
        }
    }

    private void lit(ImageView t, boolean on) {
        if (t != null) t.setImageTintList(ColorStateList.valueOf(on ? MenuActivity.ACCENT : Theme.Color.WHITE));
    }

    /** A remote key arrow of the bar (apps/core/lumen-icons), white until its key moves the lens. */
    private ImageView arrow(int icon) {
        ImageView t = Icons.view(this, icon, ARROW_DP, ColorStateList.valueOf(Theme.Color.WHITE));
        t.setLayoutParams(new LinearLayout.LayoutParams(dp(ARROW_DP), dp(ARROW_DP)));
        return t;
    }

    private int dp(int v) {
        return Ui.boxDp(this, v); // laid out in the 960x540 dp box: keeps its pixels at the stock density 240
    }
}
