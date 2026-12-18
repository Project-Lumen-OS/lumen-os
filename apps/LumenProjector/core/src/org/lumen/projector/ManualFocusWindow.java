// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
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
import org.lumen.projector.ui.ToolWindow;
import org.lumen.ui.theme.Theme;

/**
 * Manual focus of the Z9X, RS 20, HB and Play 6: a small bottom panel "Manual focus  ◀ ▶   OK/Back: done" in a
 * translucent overlay window over the picture (ToolWindow), as the stock SystemUI FocusAdjust window: the app in front
 * is never paused. As an activity it paused the player below and resumed it on close, and DRM Play Lite restarted its
 * stream then (a user report; stock Z9X HB FocusAdjust: WindowManager.addView type 2010, no activity).
 * Opening -> manualFocus(17); DPAD_LEFT DOWN (repeat 0) -> start(1), DPAD_RIGHT -> start(0), repeats -> feed, UP ->
 * stop; any other key DOWN -> stop first, then close (the volume keys pass through); a window shown over it (focus
 * loss) -> stop.
 * Lumen 1.0.8 (parity focus items 9, 10, 11): "any other key closes" as stock FocusAdjust (every key but
 * LEFT / RIGHT / BACK and service keys hides it); an autofocus start (focus key, AF card) closes it through
 * {@link #closeForAutofocus} without manualFocus(2).
 * No idle close, on every family (decision 2026-11-28, a deliberate deviation from stock FocusAdjust, which
 * hides 3 s after the last key, HIDE_MENU_DELAY_TIME 3000): no timer closes the window; a key closes it, an autofocus
 * start closes it, and HOME, recents, the assistant or sleep close it (the overlay host).
 * A Lumen tool screen (ToolWindow, org.lumen.menu.KeyTools): while it is on screen a menu panel on screen steps
 * aside, so LEFT / RIGHT / OK / BACK reach this window only, and the panel has the keys again where it was when this
 * closes; the remote's menu key (the gear) closes it like any other key.
 * The stock focus chart (org.lumen.menu.FocusChart: cp01_focus_bk, the MIRA line's short one, the centre dial) fills
 * the window behind the panel from the first frame where the model's stock has one; OK shows or hides it (tester
 * 2026-11-27, the one key that no longer closes) and the panel says so; LEFT / RIGHT turn the dial's rings.
 * All motor work goes through MotorController (its own thread).
 */
public final class ManualFocusWindow extends ToolWindow {
    private static final String TAG = Family.TAG_PREFIX + "ManualFocus";

    /** The window on screen (main thread), for {@link #closeForAutofocus}. */
    private static ManualFocusWindow sOpen;

    private final MotorController motor;
    private KeyHintView hint;
    private FocusChartView chart;
    /** Closing because an autofocus starts: leave the 17 mode without manualFocus(2). */
    private boolean closingForAf;

    private ManualFocusWindow(MotorController motor) {
        this.motor = motor;
    }

    /** From KeyReceiver (focus long press), the menu's manual focus row, the AF card or the setup app. Main thread. */
    static void open(Context ctx) {
        if (Family.focusOpenRefused(ctx)) return;
        ManualFocusWindow w = sOpen;
        if (w != null && w.isOpen()) return;                     // one window: an open one stays as it is
        try {
            Context app = ctx.getApplicationContext();
            Ui.wakeFromDream(app);
            new ManualFocusWindow(Family.focusMotor(app)).show(app);
        } catch (Throwable t) {
            Log.w(TAG, "open: " + t);
        }
    }

    /**
     * Main thread: an autofocus starts (focus key, vendor AF start event). Closes the window if it is open,
     * as stock (FocusAdjust code 2099, FocusUIV2 AF events hide it). True when a window was closed.
     */
    static boolean closeForAutofocus() {
        ManualFocusWindow w = sOpen;
        if (w == null || !w.isOpen()) return false;
        Log.i(TAG, "closed: an autofocus starts");
        w.closingForAf = true;
        w.close();
        return true;
    }

    @Override
    protected View onCreateView(Context app) {
        FrameLayout root = new Wheel(app);
        root.addView(hint(app), hintParams(app));
        // the model's stock chart (profile focus.manual chart) behind the panel from the first frame, as stock
        String style = FocusChart.style(MenuController.profile(app));
        chart = new FocusChartView(app, FocusChart.drawn(style));
        chart.setVisibility(FocusChart.shownAtOpen(style) ? View.VISIBLE : View.GONE);
        root.addView(chart, 0, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        hint.setText(app.getString(R.string.manual_focus_panel) + "     " + app.getString(R.string.lumen_focus_chart_hint));
        return root;
    }

    /** The key hint pill at the bottom centre over the chart (1.x look: the KEY_HINT_* colours). */
    private View hint(Context c) {
        hint = new KeyHintView(c);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.Color.KEY_HINT_BG);
        bg.setCornerRadius(dp(c, Theme.Radius.CHIP_FOCUS / 2));
        bg.setStroke(dp(c, Theme.Stroke.W2 / 2), Theme.Color.KEY_HINT_EDGE);
        hint.setBackground(bg);
        hint.setPaddingRelative(dp(c, Theme.Space.CHIP_PAD_H_FOCUS / 2), dp(c, Theme.Space.CHIP_PAD_V_FOCUS / 2),
                dp(c, Theme.Space.CHIP_PAD_H_FOCUS / 2), dp(c, Theme.Space.CHIP_PAD_V_FOCUS / 2));
        hint.setTextColor(Theme.Color.KEY_HINT_TEXT);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_PX, org.lumen.ui.theme.Ui.sizeSp(c, Theme.Text.HINT));
        return hint;
    }

    private static FrameLayout.LayoutParams hintParams(Context c) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = dp(c, Theme.Space.EDGE / 2);
        return lp;
    }

    private static int dp(Context c, int v) {
        return org.lumen.ui.theme.Ui.boxDp(c, v); // the 960x540 dp box: keeps its pixels at the stock density
    }

    @Override
    protected void onLayoutParams(WindowManager.LayoutParams lp) {
        lp.flags |= WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
        lp.windowAnimations = android.R.style.Animation_Toast;   // the fade of the activity theme it had
    }

    @Override
    protected boolean onOpened() {
        if (Family.focusResumeRefused(rootView().getContext())) return false;
        sOpen = this;
        closingForAf = false;
        motor.enter();                                            // manualFocus(17)
        return true;
    }

    @Override
    protected void onClosed() {
        if (sOpen == this) sOpen = null;
        if (closingForAf) motor.exitForAutofocus();               // no 2: it would interrupt the AF
        else motor.exit();                                        // stop (and leave the 17 mode)
        motor.stop();
    }

    @Override
    protected void onFocus(boolean has) {
        if (!has) motor.stop();
    }

    /** The remote's menu key (org.lumen.menu.KeyTools): stop first, then close, as every other key (stock FocusAdjust). */
    @Override
    public void onMenuKey(boolean held) {
        motor.stop();
        close();
    }

    @Override
    protected boolean onKey(KeyEvent ev) {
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
                return false;                                     // volume keys keep working
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                // OK shows or hides the chart at its first DOWN; a lone UP (the press that opened us) does nothing
                if (action == KeyEvent.ACTION_DOWN && ev.getRepeatCount() == 0 && chart != null) {
                    chart.setVisibility(chart.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
                }
                return true;
            case KeyEvent.KEYCODE_UNKNOWN:
                // a scancode no layout maps (a remote's low battery report was one): stock never delivers keyCode 0 to
                // a window (the stock window manager consumes it), so it closes nothing here either
                return true;
            default:
                break;
        }
        if (action == KeyEvent.ACTION_DOWN) {
            motor.stop();                                         // any other key: stop first, then close
            close();
        }
        return true;                                              // its UP stays here too
    }

    /**
     * 2026-11-04 (stock systemui FocusAdjust.java:586-603 and its messages 3 / 4): a mouse wheel moves the lens for
     * 200 ms per notch, re-armed by the next notch. Wheel down (VSCROLL < 0) or right (HSCROLL > 0) = stock RIGHT
     * (manualFocus 0), the other way stock LEFT (1); with SHIFT the vertical wheel counts as horizontal.
     */
    private final class Wheel extends FrameLayout {
        private int wheelDir = -1;
        private final Runnable wheelStop = () -> {
            wheelDir = -1;
            motor.stop();
        };

        Wheel(Context c) {
            super(c);
        }

        @Override
        public boolean onGenericMotionEvent(MotionEvent ev) {
            if (!Family.FOCUS_WHEEL || !isOpen() || (ev.getSource() & InputDevice.SOURCE_CLASS_POINTER) == 0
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
            if (d != wheelDir) {
                wheelDir = d;
                motor.start(d);
            } else {
                motor.feed();
            }
            removeCallbacks(wheelStop);
            postDelayed(wheelStop, 200);
            return true;
        }
    }
}
