// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import org.lumen.menu.OkPress;
import org.lumen.menu.EdgeFrame;
import org.lumen.projector.panel.EdgeFrameView;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.ui.Inter;
import org.lumen.ui.TvFocus;
import org.lumen.ui.theme.Theme;

import java.util.Locale;
import org.lumen.ui.theme.Ui;

/**
 * The stock picture rotation page of the X50 family (newsettings keystone/view/RotateWind, tree node
 * picture_screen_rotation on G0111, G0100 and G0155), from the menu's keystone.rotation row. On its HAL thread: first
 * the stock game check (GeometrySession.gameFast: refused with the stock toast, nothing sent), then the window session
 * of {@link GeometrySession} (147(1), the move auto keystone paused) and the vendor's angles ({@link ScreenRotation}:
 * nothing usable = the stock unavailable note, the page closes). LEFT / RIGHT turn by 0.5 degree, at an end the stock
 * limit note; OK or the remote's menu key (stock MENU) turn back by this session's angle; the first key that is not BACK
 * sends 185(true, 0); BACK closes at its UP: 147(0), the move auto keystone back, 185(false, 0) (RotateWind.hide).
 */
public final class RotateActivity extends GeometryActivity {
    public RotateActivity() { super(GeometryOwner.Tool.ROTATION); }

    /** The menu's row to go back to (X50Menu.AndroidSide.open), run once when the page closes with BACK. */
    static Runnable sBack;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Handler H;
    /** Stock RotateWind fastClick: keys closer than this are dropped. */
    private static final long FAST_CLICK_MS = 100;

    static {
        HandlerThread t = new HandlerThread("lumen-rotate-hal");
        t.start();
        H = new Handler(t.getLooper());
    }

    private static final RotationGmpf HAL = new RotationGmpf();
    private static final GeometrySession SESSION = new GeometrySession(HAL, GeometrySession.Kind.ROTATION);
    private static final ScreenRotation ROT = new ScreenRotation(HAL);

    private boolean closed;
    private long lastKey;
    private TextView angle;
    private EdgeFrameView frame;
    private final OkPress okPress = new OkPress();
    private ProgressBar dial;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!App.isX50() || !Menu.mayOpenOver(KeyReceiver.topPackage(this)) || refused(this)) {
            finish();
            return;
        }
        getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        FrameLayout root = new FrameLayout(this);
        // the stock RotateWind edge (keystone_zoom_bk) on the black page: it marks where the picture ends, live (org.lumen.menu.EdgeFrame)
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
        card.addView(Ui.label(this, getString(R.string.rot_title), Theme.Text.TITLE_X50, Theme.Color.WHITE, Gravity.CENTER));
        angle = Ui.label(this, "", Theme.Text.VALUE_X50_BIG, Theme.Color.WHITE, Gravity.CENTER);
        card.addView(angle);
        dial = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        dial.setProgressTintList(android.content.res.ColorStateList.valueOf(MenuActivity.ACCENT));
        card.addView(dial, new LinearLayout.LayoutParams(dp(420), dp(10)));
        TextView hint = Ui.label(this, getString(R.string.rot_hint), Theme.Text.HINT, Theme.Color.WHITE, Gravity.CENTER);
        hint.setAlpha(Theme.Alpha.MUTED_X50_HINT_A);
        hint.setPadding(0, dp(Theme.Space.CARD_PAD_V_X50_HINT / 2), 0, 0);
        card.addView(hint);
        TextView chartHint = Ui.label(this, getString(R.string.lumen_focus_chart_hint), Theme.Text.HINT, Theme.Color.WHITE, Gravity.CENTER);
        chartHint.setAlpha(Theme.Alpha.MUTED_X50_HINT_A);
        card.addView(chartHint);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = dp(Theme.Space.EDGE_X50_A / 2);           // the limit notes (toasts) show below the card
        root.addView(card, lp);
        setContentView(root);
        H.post(this::open);
    }

    @Override protected void onPause() {
        closeAll();
        super.onPause();
        if (!isFinishing()) finish();                                // never stays behind another window
    }

    /** The remote's menu key (org.lumen.menu.KeyTools): the held gear is the stock MENU, the reset. */
    @Override public void onMenuKey(boolean held) {
        if (held) key(this::reset);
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
                if (!down && !e.isCanceled()) back();                // stock: BACK at its UP
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (down) key(() -> turn(false));
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (down) key(() -> turn(true));
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (okPress.feed(e.getAction(), e.getRepeatCount(), e.getDownTime(), e.getEventTime(), e.isCanceled()) == OkPress.SHORT) frame.toggleChart();   // the test chart on / off
                return true;
            case KeyEvent.KEYCODE_MENU:
                if (Menu.cornerResetKey(code, e.getAction())) key(this::reset);   // stock: MENU at its UP
                return true;
            default:
                return true;
        }
    }

    private void key(Runnable onHal) {
        long now = SystemClock.uptimeMillis();
        if (now - lastKey < FAST_CLICK_MS) return;
        lastKey = now;
        H.post(() -> {
            if (!SESSION.isOpen()) return;
            try {
                SESSION.key();
            } catch (Exception ex) {
                Log.w(App.TAG, "rotation prepare: " + ex);
            }
            onHal.run();
        });
    }

    private void back() {
        final Runnable r = sBack;
        sBack = null;
        finish();
        if (r != null) MAIN.post(r);
    }

    // ------------------------------------------------------------------ HAL thread

    private void open() {
        try {
            if (GeometrySession.gameFast(HAL)) {
                MAIN.post(() -> leave(R.string.game_fast_rotation));
                return;
            }
            SESSION.open();
            if (!ROT.load()) {
                MAIN.post(() -> leave(R.string.rot_unavailable));
                return;
            }
            Log.i(App.TAG, "rotation: open " + ROT.min() + ".." + ROT.max() + " at " + ROT.angle());
            show();
        } catch (Exception e) {
            Log.w(App.TAG, "rotation open: " + e);
            MAIN.post(() -> leave(R.string.rot_unavailable));
        }
    }

    private void turn(boolean clockwise) {
        try {
            ScreenRotation.Step s = clockwise ? ROT.right() : ROT.left();
            if (s == ScreenRotation.Step.LIMIT) MAIN.post(() -> TvFocus.toast(this, R.string.rot_limit, false));
            else if (s == ScreenRotation.Step.REFUSED) MAIN.post(() -> TvFocus.toast(this, R.string.rot_refused, false));
        } catch (Exception e) {
            Log.w(App.TAG, "rotation: " + e);
            MAIN.post(() -> TvFocus.toast(this, R.string.rot_refused, false));
        }
        show();
    }

    private void reset() {
        try {
            if (!ROT.reset()) MAIN.post(() -> TvFocus.toast(this, R.string.rot_refused, false));
        } catch (Exception e) {
            Log.w(App.TAG, "rotation reset: " + e);
        }
        show();
    }

    private void show() {
        final float a = ROT.angle(), lo = ROT.min(), hi = ROT.max();
        MAIN.post(() -> {
            if (angle == null) return;
            angle.setText(String.format(Locale.ROOT, "%+.1f°", a).replace("+0.0", "0.0").replace('-', '\u2212'));
            dial.setMax(Math.max(1, Math.round((hi - lo) * 2)));
            dial.setProgress(Math.round((a - lo) * 2));
        });
    }

    /** A refusal before anything moved: the note, then back to the menu row. */
    private void leave(int text) {
        TvFocus.toast(this, text, false);
        back();
    }

    private void closeAll() {
        if (closed) return;
        closed = true;
        H.post(() -> {
            try {
                SESSION.close();
            } catch (Exception e) {
                Log.w(App.TAG, "rotation close: " + e);
            }
            released();
            Log.i(App.TAG, "rotation: closed");
        });
    }

    // ------------------------------------------------------------------ UI


    private int dp(int v) {
        return Ui.boxDp(this, v); // laid out in the 960x540 dp box: keeps its pixels at the stock density 240
    }
}
