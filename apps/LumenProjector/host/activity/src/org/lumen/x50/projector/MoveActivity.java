// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.menu.OkPress;
import org.lumen.menu.EdgeFrame;
import org.lumen.projector.panel.EdgeFrameView;
import org.lumen.icons.IconText;
import org.lumen.menu.FeatureId;
import org.lumen.ui.Inter;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

/**
 * The RS30's screen displacement page (menu row zoom.move, stock settings tree projection_screen > move_only,
 * newsettings OnlyDisplacementView): the arrows shift the picture, past its edge the pan-tilt head turns the projector
 * while the arrow is held (PanTiltMove, the stock PtzViewModel). BACK (its UP) closes; closing, focus loss or no key
 * repeat for LensHold.WATCHDOG_MS while the head turns stop it, and the watchdog tries a failed stop again. All HAL work
 * runs in key order on the thread "lumen-move", a repeat only when no press waits there (RepeatGate); a plain activity,
 * so the eye-protection cover stays above. Opens only where ModelMenu names zoom.move.
 */
public final class MoveActivity extends Activity {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Handler H;
    private static final Gmpf HAL = new Gmpf();
    /** support_pantilt_type 1 on the RS30: the head pans and tilts (stock hides left / right only for type 3). */
    private static final PanTiltMove MOVE = new PanTiltMove(HAL, true);
    private static final RepeatGate REPEATS = new RepeatGate();
    /** Where BACK returns (the menu row's page), set by the menu just before it opens this screen. */
    static Runnable sBack;

    static {
        HandlerThread t = new HandlerThread("lumen-move");
        t.start();
        H = new Handler(t.getLooper());
    }

    private static final Runnable WATCHDOG = () -> {
        if (!MOVE.headMoving()) return;
        Log.w(App.TAG, "pan-tilt: no key repeat for " + LensHold.WATCHDOG_MS + " ms or a failed stop, stopping");
        try {
            MOVE.stopHead();
        } catch (Exception e) {
            Log.w(App.TAG, "pan-tilt watchdog stop: " + e);
        }
        retryStop();
    };

    private boolean closed;
    private TextView status;
    private EdgeFrameView frame;
    private final OkPress okPress = new OkPress();

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!App.isX50() || !ModelMenu.of(App.bootModel()).has(FeatureId.ZOOM_MOVE)
                || !Menu.mayOpenOver(KeyReceiver.topPackage(this))) {
            finish();
            return;
        }
        getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        FrameLayout root = new FrameLayout(this);
        // the stock DigitalShiftOnlyViewNew edge (keystone_zoom_bk) on the black page: it marks where the picture ends, live (org.lumen.menu.EdgeFrame)
        frame = new EdgeFrameView(this, EdgeFrame.FRAME).withChart();
        root.addView(frame, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(dp(Theme.Space.CARD_PAD_H_X50 / 2), dp(Theme.Space.CARD_PAD_V_X50_CARD / 2), dp(Theme.Space.CARD_PAD_H_X50 / 2),
                dp(Theme.Space.CARD_PAD_V_X50_CARD / 2));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(MenuActivity.PANEL);
        bg.setCornerRadius(dp(Theme.Radius.CARD_X50 / 2));
        card.setBackground(bg);
        card.addView(Ui.label(this, getString(R.string.lumen_m_zoom_move), Theme.Text.TITLE_X50, Theme.Color.WHITE, Gravity.CENTER));
        status = Ui.label(this, "", Theme.Text.BODY_STRONG, Theme.Color.WHITE, Gravity.CENTER);
        // the four remote arrows as key icons of the shared icon set (apps/core/lumen-icons), not text glyphs
        status.setText(IconText.keys(this,
                "" + IconText.LEFT + "  " + IconText.UP + "  " + IconText.DOWN + "  " + IconText.RIGHT));
        card.addView(status);
        TextView hint = Ui.label(this, getString(R.string.lumen_m_move_hint), Theme.Text.HINT, Theme.Color.WHITE, Gravity.CENTER);
        hint.setAlpha(Theme.Alpha.MUTED_X50_HINT_A);
        card.addView(hint);
        TextView chartHint = Ui.label(this, getString(R.string.lumen_focus_chart_hint), Theme.Text.HINT, Theme.Color.WHITE, Gravity.CENTER);
        chartHint.setAlpha(Theme.Alpha.MUTED_X50_HINT_A);
        card.addView(chartHint);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = dp(Theme.Space.EDGE / 2);
        root.addView(card, lp);
        setContentView(root);
    }

    @Override protected void onResume() {
        super.onResume();
        if (closed) return;
        H.post(() -> {
            try {
                MOVE.open();
                Log.i(App.TAG, "screen displacement: open");
            } catch (Exception e) {
                Log.w(App.TAG, "screen displacement open: " + e);
            }
        });
    }

    @Override protected void onPause() {
        closeAll();
        super.onPause();
        if (!isFinishing()) finish();                                // never stays behind another window
    }

    @Override public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (!has) H.post(MoveActivity::stopHeadNow);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        switch (code) {
            case KeyEvent.KEYCODE_VOLUME_UP:
            case KeyEvent.KEYCODE_VOLUME_DOWN:
            case KeyEvent.KEYCODE_VOLUME_MUTE:
                return super.dispatchKeyEvent(e);
            case KeyEvent.KEYCODE_BACK:
                if (!down) back();                                   // stock: BACK at its UP
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (okPress.feed(e.getAction(), e.getRepeatCount(), e.getDownTime(), e.getEventTime(), e.isCanceled()) == OkPress.SHORT) frame.toggleChart();   // the test chart on / off
                return true;
            default:
        }
        if (PanTiltMove.direction(code) == 0) return true;
        if (!down) H.post(() -> release(code));                      // any UP, also a cancelled one
        else if (REPEATS.offer(e.getRepeatCount())) H.post(() -> press(code));
        return true;
    }

    private void back() {
        final Runnable r = sBack;
        sBack = null;
        finish();
        if (r != null) MAIN.post(r);
    }

    // ------------------------------------------------------------------ HAL thread

    private void press(int code) {
        REPEATS.taken();
        try {
            PanTiltStep s = MOVE.down(code);
            H.removeCallbacks(WATCHDOG);
            if (MOVE.headMoving()) H.postDelayed(WATCHDOG, LensHold.WATCHDOG_MS);
            if (s == PanTiltStep.HEAD) Log.i(App.TAG, "pan-tilt: head turns (key " + code + ")");
        } catch (Exception ex) {
            Log.w(App.TAG, "screen displacement key " + code + ": " + ex);
        }
    }

    private static void release(int code) {
        H.removeCallbacks(WATCHDOG);
        try {
            MOVE.up(code);
        } catch (Exception ex) {
            Log.w(App.TAG, "pan-tilt stop: " + ex);
        }
        retryStop();
    }

    private static void stopHeadNow() {
        H.removeCallbacks(WATCHDOG);
        try {
            MOVE.stopHead();
        } catch (Exception ex) {
            Log.w(App.TAG, "pan-tilt stop: " + ex);
        }
        retryStop();
    }

    /** A stop failed and the head may still turn: the watchdog tries again (PanTiltMove.retryStop bounds it). */
    private static void retryStop() {
        if (MOVE.retryStop()) H.postDelayed(WATCHDOG, LensHold.WATCHDOG_MS);
    }

    private void closeAll() {
        if (closed) return;
        closed = true;
        H.post(() -> {
            H.removeCallbacks(WATCHDOG);
            try {
                MOVE.close();
            } catch (Exception ex) {
                Log.w(App.TAG, "screen displacement close: " + ex);
            }
            retryStop();
            Log.i(App.TAG, "screen displacement: closed");
        });
    }

    // ------------------------------------------------------------------ UI


    private int dp(int v) {
        return Ui.boxDp(this, v); // laid out in the 960x540 dp box: keeps its pixels at the stock density 240
    }
}
