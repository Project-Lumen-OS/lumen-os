// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.Intent;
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
import android.widget.TextView;

import java.util.Locale;

import org.lumen.menu.OkPress;
import org.lumen.menu.EdgeFrame;
import org.lumen.projector.panel.EdgeFrameView;
import org.lumen.menu.LensSpot;
import org.lumen.menu.MenuSpec;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.geometry.MotorThread;
import org.lumen.projector.geometry.Way;
import org.lumen.projector.panel.QuickPanel;
import org.lumen.projector.panel.ShiftRangeView;
import org.lumen.ui.Inter;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

/**
 * The stock X50 zoom and lens shift screen (t20, decision 2026-11-10): settings tree projection_screen >
 * zoom_and_optical_shift, newsettings ZoomMoveWind.showZoomAndOpticalShift -> ZoomMoveView. Two pages, the zoom first
 * (stock TabListView): OK (its UP) switches, BACK (its UP) closes, MENU (its UP) runs the whole stock keystone reset
 * (KeyStoneManager.resetKeyStone(false) = Sequences.keystoneReset: 38 / 84 / 85, 11(50), 63(5, 10), 88(13, 0f)) and
 * opens the zoom session again 500 ms later. Zoom page: LEFT / RIGHT, Zoom (stock ZoomStateView, one step per key DOWN,
 * at most every 220 ms). Shift page: the arrows held move the lens, the UP stops it, LensHold (stock
 * TiltShiftLensViewModel) with the watchdog; the stock range picture (DisplacementCell: ShiftRangeView over LensSpot)
 * shows only what the vendor answers: LensFollow reads when the page opens and from everything that can move the lens
 * until it rests, a key, a stop, the watchdog, the reset. The line under it names a lens that moves, stands at an end, did
 * not move or whose position is unknown. Opening: SystemManager 147 setPushPullScreenState(1), ProjectorFocusManager
 * 104 setTiltShiftKstAlgInfo, 112(false) and the zoom session; closing (BACK, HOME, focus loss, the eye cover): the lens
 * stops, Zoom.close (autoFocus(47) after an optical change, zoomFinish(0), setKstPrepare(false, 2)), LensHold.hide
 * (setKstPrepare(false, 1)), 147(0). Not sent (README.md, design notes): the stock close's generateLogoByTrapezoid(0)
 * (DisplayManager 56, a REVIEW row), the data reporter reads and the vendor.mstar.osd.manualkeystone property.
 * All HAL work runs in key order on the thread "lumen-lens"; a plain activity, so the eye-protection cover stays above.
 * A Lumen tool screen (GeometryActivity, org.lumen.menu.KeyTools): the held gear is the stock MENU (the X50 remote sends
 * MENU for a held gear), a short gear switches fine shift steps on the shift page and does nothing on the size page
 * (never the quick menu over the lens).
 */
public final class LensActivity extends GeometryActivity {
    static final String EXTRA_FROM_MENU = "org.lumen.x50.projector.extra.FROM_MENU";
    /** Stock ZoomMoveView MENU: initZoom again 500 ms after resetKeyStone. */
    static final long REOPEN_AFTER_RESET_MS = 500;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Handler H;
    private static final ZoomGmpf HAL = new ZoomGmpf();
    private static final Zoom ZOOM = new Zoom(HAL);
    private static final LensOpen SCREEN = new LensOpen(HAL, ZOOM);
    private static final LensHold LENS = new LensHold(HAL);
    private static final LensFollow FOLLOW = new LensFollow(HAL);
    /** The page whose range picture is on screen, null = nobody looks at the lens and nothing is read. */
    private static volatile LensActivity sWatching;

    static {
        HandlerThread t = new HandlerThread("lumen-lens");
        t.start();
        H = new Handler(t.getLooper());
    }

    private static final MotorThread MOTOR = new MotorThread(H, LENS.motor(), Unit.TAG, "lens shift", () -> {
        LENS.timeUp();
        follow(LensFollow.AFTER_A_STOP, 0);
    });
    private static final Runnable READ = LensActivity::readShift;

    public LensActivity() { super(GeometryOwner.Tool.ZOOM); }

    private boolean fromMenu, shiftPage, closed;
    /** Fine steps of the shift page: the short gear switches them; every screen opens without. */
    private boolean fine;
    private long lastZoomKey, lastFineKey;
    private TextView tabSize, tabShift, status, hint;
    private EdgeFrameView frame;
    private final OkPress okPress = new OkPress();
    private ShiftRangeView range;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!Unit.known() || !EyeCover.allows(this, "zoom and shift")
                || ModelMenu.lacks(Unit.model(), org.lumen.menu.FeatureId.ZOOM)      // no lens: G0153
                || refused(this)) {
            finish();
            return;
        }
        fromMenu = getIntent().getBooleanExtra(EXTRA_FROM_MENU, false);
        getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        FrameLayout root = new FrameLayout(this);
        // the stock ZoomMoveView edge (keystone_zoom_move_bk) on the black page: it marks where the picture ends, live (org.lumen.menu.EdgeFrame)
        frame = new EdgeFrameView(this, EdgeFrame.GUIDES).withChart();
        root.addView(frame, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(dp(Theme.Space.CARD_PAD_H_X50 / 2), dp(Theme.Space.CARD_PAD_V_X50_CARD / 2), dp(Theme.Space.CARD_PAD_H_X50 / 2),
                dp(Theme.Space.CARD_PAD_V_X50_CARD / 2));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.Color.SHEET_1X);
        bg.setCornerRadius(dp(Theme.Radius.CARD_X50 / 2));
        card.setBackground(bg);
        TextView title = Ui.label(this, getString(R.string.zs_title), Theme.Text.TITLE_X50, Theme.Color.WHITE, Gravity.CENTER);
        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setGravity(Gravity.CENTER);
        tabSize = Ui.label(this, getString(R.string.zs_mode_size), Theme.Text.LABEL_X50_TAB, Theme.Color.WHITE, Gravity.CENTER);
        tabShift = Ui.label(this, getString(R.string.zs_mode_shift), Theme.Text.LABEL_X50_TAB, Theme.Color.WHITE, Gravity.CENTER);
        tabSize.setPadding(dp(Theme.Space.CHIP_PAD_H / 2), dp(Theme.Space.CHIP_PAD_V_X50 / 2), dp(Theme.Space.CHIP_PAD_H / 2),
                dp(Theme.Space.CHIP_PAD_V_X50 / 2));
        tabShift.setPadding(dp(Theme.Space.CHIP_PAD_H / 2), dp(Theme.Space.CHIP_PAD_V_X50 / 2), dp(Theme.Space.CHIP_PAD_H / 2),
                dp(Theme.Space.CHIP_PAD_V_X50 / 2));
        tabs.addView(tabSize);
        tabs.addView(tabShift);
        status = Ui.label(this, getString(R.string.zoom_wait), Theme.Text.BODY_STRONG, Theme.Color.WHITE, Gravity.CENTER);
        hint = Ui.label(this, "", Theme.Text.HINT, Theme.Color.WHITE, Gravity.CENTER);
        hint.setAlpha(Theme.Alpha.MUTED_X50_HINT_A);
        range = new ShiftRangeView(this);
        card.addView(title);
        card.addView(tabs);
        card.addView(range);
        card.addView(status);
        card.addView(hint);
        TextView chartHint = Ui.label(this, getString(R.string.lumen_focus_chart_hint), Theme.Text.HINT, Theme.Color.WHITE, Gravity.CENTER);
        chartHint.setAlpha(Theme.Alpha.MUTED_X50_HINT_A);
        card.addView(chartHint);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = dp(Theme.Space.EDGE / 2);
        root.addView(card, lp);
        setContentView(root);
        showPage();
    }

    @Override protected void onResume() {
        super.onResume();
        if (closed) return;
        H.post(() -> {
            for (String f : SCREEN.open()) Log.w(Unit.TAG, "zoom open: " + f);   // each stock call on its own (LensOpen)
            Log.i(Unit.TAG, "zoom: open, position " + ZOOM.position() + " of " + ZOOM.max() + " ready " + ZOOM.ready()
                    + (ZOOM.ready() ? "" : " (" + ZOOM.problem() + ")"));
            showZoom(null);
        });
    }

    @Override protected void onPause() {
        closeAll();
        super.onPause();
        if (!isFinishing()) finish();                                // never stays behind another window
    }

    @Override public void onWindowFocusChanged(boolean has) {
        super.onWindowFocusChanged(has);
        if (!has) stop();
    }

    /** The remote's menu key (org.lumen.menu.KeyTools): a held gear is the stock MENU press (DOWN, then the reset). */
    @Override public void onMenuKey(boolean held) {
        if (closed) return;
        if (!held) {
            // a short gear on the shift page switches fine steps (stock has none; off on every open)
            if (shiftPage) {
                fine = !fine;
                Log.i(Unit.TAG, "lens shift: fine steps " + (fine ? "on" : "off"));
                showPage();
            }
            return;
        }
        firstKey();
        reset();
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
                if (!down) finish();                                 // stock ZoomMoveView: BACK at its UP
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                // OK at its UP: the test chart on / off (stock shows none); hold OK: Size / Position (stock: OK, setNextSelect)
                int press = okPress.feed(e.getAction(), e.getRepeatCount(), e.getDownTime(), e.getEventTime(), e.isCanceled());
                if (press == OkPress.SHORT) frame.toggleChart();
                else if (press == OkPress.HOLD) switchPage();
                return true;
            case KeyEvent.KEYCODE_MENU:
                if (down && e.getRepeatCount() == 0) firstKey();
                if (!down) reset();
                return true;
            default:
        }
        Way k = arrow(code);
        if (k == null) return true;
        if (!shiftPage) {
            if (down) firstKey();
            if (down && (k == Way.LEFT || k == Way.RIGHT)) {
                long now = SystemClock.elapsedRealtime();
                if (now - lastZoomKey < Zoom.DEBOUNCE_MS) return true;   // stock fastClickTime, repeats included
                lastZoomKey = now;
                final int dir = k == Way.LEFT ? 1 : -1;
                H.post(() -> {
                    ZoomResult r;
                    try {
                        r = ZOOM.step(dir);
                    } catch (Exception ex) {
                        Log.w(Unit.TAG, "zoom step " + dir + ": " + ex);
                        r = ZoomResult.REFUSED;
                    }
                    Log.i(Unit.TAG, "zoom: " + (dir > 0 ? "LEFT" : "RIGHT") + " " + r + ", position " + ZOOM.position()
                            + " of " + ZOOM.max());
                    showZoom(r);
                });
            }
            return true;
        }
        if (fine) {
            // fine steps: every DOWN (repeats too, at most one per FINE_GAP_MS) is one counted move; the UP sends nothing
            if (down) {
                long now = SystemClock.elapsedRealtime();
                if (now - lastFineKey < LensHold.FINE_GAP_MS) return true;
                lastFineKey = now;
                nudge(k);
            }
            return true;
        }
        if (down && e.getRepeatCount() == 0) press(k);
        else if (down) MOTOR.feed();
        else stop();                                                 // any UP, also a cancelled one
        return true;
    }

    // ------------------------------------------------------------------ pages

    private void firstKey() {
        final boolean shift = shiftPage;
        H.post(() -> {
            try {
                if (shift) LENS.firstKey(); else ZOOM.firstKey();
            } catch (Exception e) {
                Log.w(Unit.TAG, "kst prepare: " + e);
            }
        });
    }

    /** Stock ZoomMoveView OK: the other page; the one left sends its setKstPrepare(false, type). */
    private void switchPage() {
        shiftPage = !shiftPage;
        final boolean toShift = shiftPage;
        sWatching = toShift ? this : null;
        showPage();
        H.post(() -> {
            try {
                if (toShift) {
                    ZOOM.hide();
                    HAL.shiftPage(true);
                    FOLLOW.open();
                    readShift();
                } else {
                    LENS.hide();
                    ZOOM.open();                                     // stock initZoom(true): zoomFinish(0), zoomStart(0)
                    HAL.shiftPage(false);
                }
            } catch (Exception e) {
                Log.w(Unit.TAG, "page switch: " + e);
            }
            if (!toShift) showZoom(null);
        });
    }

    /** Stock ZoomMoveView MENU (its UP): the lens stops, the whole keystone reset, the zoom session again 500 ms later. */
    private void reset() {
        stop();
        H.post(() -> {
            try {
                Sequences.keystoneReset(HAL);
                Log.i(Unit.TAG, "zoom / shift: keystone reset sent (38 / 84 / 85, 11(50), 63(5,10), 88(13,0))");
            } catch (Exception e) {
                Log.w(Unit.TAG, "zoom / shift reset: " + e);
            }
            LENS.forget();
            follow(LensFollow.AFTER_A_RESET, 0);                     // the lens travels home
        });
        H.postDelayed(() -> {
            if (closed) return;
            try {
                ZOOM.open();
            } catch (Exception e) {
                Log.w(Unit.TAG, "zoom reopen: " + e);
            }
            showZoom(null);
        }, REOPEN_AFTER_RESET_MS);
        status.setText(R.string.done);
    }

    // ------------------------------------------------------------------ the network API's steps (DirectLens)

    /**
     * The network API's zoom or lens shift steps (X50Menu.AndroidSide.lensStep): DirectLens over this screen's engines
     * on its thread, after any queued screen work; blocks the caller (never the main thread) until the close went out.
     */
    static org.lumen.menu.ProjectorFeatures.Result direct(String motor, String dir, int steps) {
        java.util.concurrent.atomic.AtomicReference<org.lumen.menu.ProjectorFeatures.Result> got =
                new java.util.concurrent.atomic.AtomicReference<>(org.lumen.menu.ProjectorFeatures.Result.failed(null));
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        MOTOR.post("steps", () -> {
            try {
                DirectLens d = new DirectLens(HAL, ZOOM, SCREEN, LENS, org.lumen.menu.LensPulse.THREAD);
                got.set(org.lumen.menu.ProjectorFeatures.LensSteps.ZOOM.equals(motor) ? d.zoom(dir, steps) : d.shift(dir, steps));
                Log.i(Unit.TAG, "lens " + motor + " " + dir + " x" + steps + ": " + got.get()
                        + (d.problems().isEmpty() ? "" : " " + d.problems()));
            } catch (RuntimeException e) {
                Log.w(Unit.TAG, "lens " + motor + " " + dir + ": " + e);
            } finally {
                done.countDown();
            }
        });
        try {
            done.await(DIRECT_WAIT_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return got.get();
    }

    /** The longest a step call waits for the screen's thread: ten zoom presses and the close with its autofocus. */
    static final long DIRECT_WAIT_MS = 30_000;

    // ------------------------------------------------------------------ lens shift motor (as Focuser)

    private static void press(Way k) {
        MOTOR.post("" + k, () -> {
            follow(0, LensFollow.EVERY_MS);
            LENS.press(k);
        });
    }

    /** The shift page's settle after fine presses (LensHold.settle: 105 once the presses stopped). */
    private static final Runnable SETTLE = () -> {
        try {
            LENS.settle();
        } catch (Exception e) {
            Log.w(Unit.TAG, "lens shift settle: " + e);
        }
    };

    /** One fine press (LensHold.nudge), then the settle and the range read once the presses stop. */
    private void nudge(Way k) {
        MOTOR.post("fine " + k, () -> {
            H.removeCallbacks(SETTLE);
            H.postDelayed(SETTLE, LensHold.FINE_SETTLE_MS);
            follow(1, LensHold.FINE_SETTLE_MS);
            if (!LENS.nudge(k)) Log.i(Unit.TAG, "lens shift: fine " + k + " at the end or from an unknown position, nothing sent");
        });
    }

    private static void stop() {
        MOTOR.post("stop", () -> {
            if (LENS.stop()) follow(LensFollow.AFTER_A_STOP, 0);
        });
    }

    /** Leaving the screen any way: the lens stops, both pages close, 147(0); once. */
    private void closeAll() {
        if (closed) return;
        closed = true;
        final boolean back = fromMenu;
        if (sWatching == this) sWatching = null;
        H.post(() -> {
            MOTOR.run("stop", LENS::stop);
            try {
                ZOOM.close();
            } catch (Exception e) {
                Log.w(Unit.TAG, "zoom close: " + e);
            }
            try {
                LENS.hide();
            } catch (Exception e) {
                Log.w(Unit.TAG, "lens shift close: " + e);
            }
            String left = SCREEN.leave();
            if (left != null) Log.w(Unit.TAG, "push pull state 0: " + left);
            released();
            Log.i(Unit.TAG, "zoom / shift: closed");
        });
        if (back) QuickPanel.show(this, MenuSpec.KEYSTONE);
    }

    // ------------------------------------------------------------------ UI

    private void showPage() {
        tabSize.setTextColor(shiftPage ? Theme.Color.WHITE : Theme.Color.LUMEN_BLUE);
        tabShift.setTextColor(shiftPage ? Theme.Color.LUMEN_BLUE : Theme.Color.WHITE);
        tabSize.setAlpha(shiftPage ? Theme.Alpha.DIM : 1f);
        tabShift.setAlpha(shiftPage ? 1f : Theme.Alpha.DIM);
        hint.setText(shiftPage ? R.string.zs_hint_shift : R.string.zs_hint_size);
        range.setVisibility(shiftPage ? android.view.View.VISIBLE : android.view.View.GONE);
        if (shiftPage) shiftLine(0);
    }

    /** The line of the shift page: what the lens does now, 0 = its fine steps (the gear hint, in the accent colour while on). */
    private void shiftLine(int text) {
        status.setTextColor(text == 0 && fine ? Theme.Color.LUMEN_BLUE : Theme.Color.WHITE);
        status.setText(text != 0 ? text : fine ? R.string.zs_fine_on : R.string.zs_fine_hint);
    }

    /** On "lumen-lens": something may move the lens from now on, the range picture follows it (LensFollow). */
    private static void follow(int reads, long after) {
        FOLLOW.begin(reads);
        H.removeCallbacks(READ);
        H.postDelayed(READ, after);
    }

    /** On "lumen-lens": one read of the lens for the page on screen, and the next one while it may still move. */
    private static void readShift() {
        LensActivity page = sWatching;
        if (page == null) return;
        LensSpot now = FOLLOW.read();
        int text = text(FOLLOW.state(LENS));
        MAIN.post(() -> {
            if (page.isFinishing() || !page.shiftPage) return;
            page.range.show(now);
            page.shiftLine(text);
        });
        H.removeCallbacks(READ);
        if (FOLLOW.again(LENS.moving())) H.postDelayed(READ, LensFollow.EVERY_MS);
    }

    private static int text(LensFollow.State s) {
        switch (s) {
            case MOVES: return R.string.lm_moving;
            case AT_END: return R.string.lumen_the_picture_is_at_the;
            case REFUSED: return R.string.zs_refused;
            case UNKNOWN: return R.string.lens_unknown;
            default: return 0;
        }
    }

    /** The zoom position text (any thread). */
    private void showZoom(ZoomResult r) {
        final String t;
        if (r == ZoomResult.AT_MAX) t = getString(R.string.zoom_limit_big);
        else if (r == ZoomResult.AT_MIN) t = getString(R.string.zoom_limit_small);
        else if (r == ZoomResult.REFUSED) t = getString(R.string.zs_refused);
        else if (!ZOOM.ready()) t = getString(R.string.zs_unavailable);
        else t = getString(R.string.zoom_position, ZOOM.max() - ZOOM.position() + 1, ZOOM.max() + 1)
                + String.format(Locale.ROOT, "   %.2fx - %.2fx", ZOOM.startRatio(), ZOOM.endRatio());
        MAIN.post(() -> {
            if (!shiftPage && !isFinishing()) status.setText(t);
        });
    }

    private static Way arrow(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP: return Way.UP;
            case KeyEvent.KEYCODE_DPAD_DOWN: return Way.DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT: return Way.LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return Way.RIGHT;
            default: return null;
        }
    }


    private int dp(int v) {
        return Ui.boxDp(this, v); // laid out in the 960x540 dp box: keeps its pixels at the stock density 240
    }
}
