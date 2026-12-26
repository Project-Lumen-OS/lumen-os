// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import android.content.Context;
import android.util.Log;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;

import org.lumen.projector.panel.FocusCard;
import org.lumen.projector.ui.ToolWindow;

/**
 * The manual focus of the overlay projectors ({@link FocusCard}) in a window over the picture (ToolWindow), as the stock SystemUI
 * FocusAdjust: the app in front is never paused. As an activity it paused the player below, and DRM films began anew when it
 * closed (a user report).
 * It opens with manualFocus(17). A window that is shown over it (the focus goes) stops the lens. An autofocus that starts (the focus
 * key, its card) closes it through {@link #closeForAutofocus} without manualFocus(2); HOME, recents, the assistant and sleep close it
 * through the overlay host. A menu panel on screen steps aside meanwhile and is back where it was afterwards; the gear closes this
 * window like any other key. All motor work goes through MotorController (its own thread).
 */
public final class ManualFocusWindow extends ToolWindow {
    private static final String TAG = Family.TAG_PREFIX + "ManualFocus";

    /** The window on screen (main thread), for {@link #closeForAutofocus}. */
    private static ManualFocusWindow sOpen;

    private final MotorController motor;
    private FocusCard card;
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
        card = new FocusCard(app, motor);
        FrameLayout root = new Wheel(app);
        root.addView(card.view(), new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return root;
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

    /** The remote's menu key (org.lumen.projector.ui.KeyTools): stop first, then close, as every other key (stock FocusAdjust). */
    @Override
    public void onMenuKey(boolean held) {
        motor.stop();
        close();
    }

    @Override
    protected boolean onKey(KeyEvent ev) {
        FocusCard.Answer a = card.key(ev);
        if (a == FocusCard.Answer.CLOSES) close();
        return a != FocusCard.Answer.PASSES;
    }

    /**
     * As the stock (systemui FocusAdjust.java:586-603 and its messages 3 / 4): a mouse wheel moves the lens for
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
