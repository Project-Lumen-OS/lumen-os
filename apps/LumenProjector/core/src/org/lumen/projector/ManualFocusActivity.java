// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;

import org.lumen.icons.KeyHintView;
import org.lumen.menu.FocusChart;
import org.lumen.projector.panel.FocusChartView;
import org.lumen.projector.panel.MenuController;
import org.lumen.projector.ui.ToolActivity;
import org.lumen.ui.theme.Theme;

/**
 * Translucent manual-focus overlay: small bottom panel "Manual focus  ◀ ▶   OK/Back: done".
 * onResume -> manualFocus(17); DPAD_LEFT DOWN (repeat 0) -> start(1), DPAD_RIGHT -> start(0),
 * repeats -> feed, UP -> stop; any other key DOWN -> stop first, then close (the volume keys pass
 * through); onPause / onStop / focus loss -> stop.
 * Lumen 1.0.8 (parity focus items 9, 10, 11): "any other key closes" as stock FocusAdjust (every key but
 * LEFT / RIGHT / BACK and service keys hides it); an autofocus start (focus key, AF card) closes it through
 * {@link #closeForAutofocus} without manualFocus(2).
 * No idle close, on every family (decision 2026-11-28, a deliberate deviation from stock FocusAdjust, which
 * hides 3 s after the last key, HIDE_MENU_DELAY_TIME 3000): no timer closes the window; a key closes it, an autofocus
 * start closes it, and another window or sleep taking the front closes it at onPause.
 * A Lumen tool screen (ToolActivity, org.lumen.menu.KeyTools): while it is in front a menu panel on screen steps
 * aside, so LEFT / RIGHT / OK / BACK reach this window only, and the panel has the keys again where it was when this
 * closes; the remote's menu key (the gear) closes it like any other key.
 * The stock focus chart (org.lumen.menu.FocusChart: cp01_focus_bk, the MIRA line's short one, the centre dial) fills
 * the window behind the panel from the first frame where the model's stock has one; OK shows or hides it (tester
 * 2026-11-27, the one key that no longer closes) and the panel says so; LEFT / RIGHT turn the dial's rings.
 * All motor work goes through MotorController (its own thread).
 */
public final class ManualFocusActivity extends ToolActivity {
    private static final String TAG = Family.TAG_PREFIX + "ManualFocus";

    /** The window on screen (main thread), for {@link #closeForAutofocus}. */
    private static ManualFocusActivity sOpen;

    private MotorController motor;
    private KeyHintView hint;
    private FocusChartView chart;
    /** Closing because an autofocus starts: leave the 17 mode without manualFocus(2). */
    private boolean closingForAf;

    /** From KeyReceiver (focus long press) or the settings screen. Main thread. */
    static void open(Context ctx) {
        if (Family.focusOpenRefused(ctx)) return;
        try {
            Intent i = new Intent(ctx, ManualFocusActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            Ui.wakeFromDream(ctx);
            ctx.startActivity(i);
        } catch (Throwable t) {
            Log.w(TAG, "open: " + t);
        }
    }

    /**
     * Main thread: an autofocus starts (focus key, vendor AF start event). Closes the window if it is open,
     * as stock (FocusAdjust code 2099, FocusUIV2 AF events hide it). True when a window was closed.
     */
    static boolean closeForAutofocus() {
        ManualFocusActivity a = sOpen;
        if (a == null || a.isFinishing()) return false;
        Log.i(TAG, "closed: an autofocus starts");
        a.closingForAf = true;
        a.finish();
        return true;
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        try {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            setContentView(hintRoot());
            // the model's stock chart (profile focus.manual chart) behind the panel from the first frame, as stock
            String style = FocusChart.style(MenuController.profile(this));
            chart = new FocusChartView(this, FocusChart.drawn(style));
            chart.setVisibility(FocusChart.shownAtOpen(style) ? View.VISIBLE : View.GONE);
            ((ViewGroup) findViewById(android.R.id.content)).addView(chart, 0,
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            hint.setText(getString(R.string.manual_focus_panel) + "     "
                    + getString(R.string.lumen_focus_chart_hint));
            motor = Family.focusMotor(this);
        } catch (Throwable t) {
            Log.e(TAG, "onCreate", t);
            finish();
        }
    }

    /** The key hint pill at the bottom centre over the chart (1.x look: the KEY_HINT_* colours). */
    private View hintRoot() {
        hint = new KeyHintView(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.Color.KEY_HINT_BG);
        bg.setCornerRadius(dp(Theme.Radius.CHIP_FOCUS / 2));
        bg.setStroke(dp(Theme.Stroke.W2 / 2), Theme.Color.KEY_HINT_EDGE);
        hint.setBackground(bg);
        hint.setPaddingRelative(dp(Theme.Space.CHIP_PAD_H_FOCUS / 2), dp(Theme.Space.CHIP_PAD_V_FOCUS / 2), dp(Theme.Space.CHIP_PAD_H_FOCUS / 2),
                dp(Theme.Space.CHIP_PAD_V_FOCUS / 2));
        hint.setTextColor(Theme.Color.KEY_HINT_TEXT);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_PX, org.lumen.ui.theme.Ui.sizeSp(this, Theme.Text.HINT));
        FrameLayout root = new FrameLayout(this);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = dp(Theme.Space.EDGE / 2);
        root.addView(hint, lp);
        return root;
    }

    private int dp(int v) {
        return px(TypedValue.COMPLEX_UNIT_DIP, v);
    }

    /** A size in whole pixels, rounded as a resource dimension is (getDimensionPixelSize). */
    private int px(int unit, int v) {
        int p = (int) (TypedValue.applyDimension(unit, v, getResources().getDisplayMetrics()) + 0.5f);
        return p != 0 || v == 0 ? p : 1;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (motor == null) return;
        if (Family.focusResumeRefused(this)) { finish(); return; }
        sOpen = this;
        closingForAf = false;
        motor.enter();                                            // manualFocus(17)
    }

    @Override
    protected void onPause() {
        if (sOpen == this) sOpen = null;
        if (motor != null) {
            if (closingForAf) motor.exitForAutofocus();          // no 2: it would interrupt the AF
            else motor.exit();                                    // stop (and leave the 17 mode)
        }
        super.onPause();
        if (!isFinishing()) finish();                             // an overlay never stays in the background
    }

    @Override
    protected void onStop() {
        if (motor != null) motor.stop();
        super.onStop();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus && motor != null) motor.stop();
    }

    /** The remote's menu key (org.lumen.menu.KeyTools): stop first, then close, as every other key (stock FocusAdjust). */
    @Override
    public void onMenuKey(boolean held) {
        if (motor != null) motor.stop();
        if (!isFinishing()) finish();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent ev) {
        if (motor == null) return super.dispatchKeyEvent(ev);
        final int code = ev.getKeyCode();
        final int action = ev.getAction();
        if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (action == KeyEvent.ACTION_DOWN) {
                if (ev.getRepeatCount() == 0) motor.start(code == KeyEvent.KEYCODE_DPAD_LEFT ? 1 : 0);
                else motor.feed();
                if (chart != null) chart.turn(code == KeyEvent.KEYCODE_DPAD_LEFT ? 1 : -1);
            } else if (action == KeyEvent.ACTION_UP) {
                motor.stop();                                     // any UP, also canceled
            }
            return true;
        }
        switch (code) {
            case KeyEvent.KEYCODE_VOLUME_UP:
            case KeyEvent.KEYCODE_VOLUME_DOWN:
            case KeyEvent.KEYCODE_VOLUME_MUTE:
                return super.dispatchKeyEvent(ev);                // volume keys keep working
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                // OK shows or hides the chart at its first DOWN; a lone UP (the press that opened us) does nothing
                if (action == KeyEvent.ACTION_DOWN && ev.getRepeatCount() == 0 && chart != null) {
                    chart.setVisibility(chart.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
                }
                return true;
            default:
                break;
        }
        if (action == KeyEvent.ACTION_DOWN) {
            motor.stop();                                         // any other key: stop first, then close
            if (!isFinishing()) finish();
        }
        return true;                                              // its UP stays here too
    }

    /**
     * 2026-11-04 (stock systemui FocusAdjust.java:586-603 and its messages 3 / 4): a mouse wheel moves the lens for
     * 200 ms per notch, re-armed by the next notch. Wheel down (VSCROLL < 0) or right (HSCROLL > 0) = stock RIGHT
     * (manualFocus 0), the other way stock LEFT (1); with SHIFT the vertical wheel counts as horizontal.
     */
    private int wheelDir = -1;
    private final Runnable wheelStop = () -> {
        wheelDir = -1;
        if (motor != null) motor.stop();
    };

    @Override
    public boolean onGenericMotionEvent(MotionEvent ev) {
        if (!Family.FOCUS_WHEEL || motor == null || (ev.getSource() & InputDevice.SOURCE_CLASS_POINTER) == 0
                || ev.getAction() != MotionEvent.ACTION_SCROLL) {
            return super.onGenericMotionEvent(ev);
        }
        float v, h;
        if ((ev.getMetaState() & KeyEvent.META_SHIFT_ON) != 0) {
            h = ev.getAxisValue(MotionEvent.AXIS_VSCROLL);
            v = 0f;
        } else {
            v = -ev.getAxisValue(MotionEvent.AXIS_VSCROLL);
            h = ev.getAxisValue(MotionEvent.AXIS_HSCROLL);
        }
        if (v == 0f && h == 0f) return true;
        int d = (h > 0f || v > 0f) ? 0 : 1;                       // 0 = stock RIGHT, 1 = stock LEFT
        android.os.Handler main = getWindow().getDecorView().getHandler();
        if (d != wheelDir) {
            wheelDir = d;
            motor.start(d);
        } else {
            motor.feed();
        }
        if (main != null) {
            main.removeCallbacks(wheelStop);
            main.postDelayed(wheelStop, 200);
        } else {
            motor.stop();
            wheelDir = -1;
        }
        return true;
    }
}
