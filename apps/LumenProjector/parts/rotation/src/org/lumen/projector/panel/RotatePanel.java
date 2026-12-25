// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.menu.OkPress;
import org.lumen.menu.EdgeFrame;
import org.lumen.projector.R;
import org.lumen.projector.Ui;
import org.lumen.projector.geometry.CardVendor;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.ui.Panel;
import org.lumen.projector.ui.PanelHost;
import org.lumen.projector.ui.PanelTheme;

import java.util.Locale;
import org.lumen.ui.theme.Theme.Text;

/**
 * "Picture rotation", the stock RotateWind (picture_screen_rotation), one card for every projector: straightens a picture that
 * sits slightly tilted on the screen, because the projector does not stand level, with the keystone engine and without moving
 * anything. The stock frame shows the edge of the picture. RIGHT turns 0.5 degrees clockwise and LEFT against the clock, the gear
 * goes back to the angle that the card opened with, OK shows the test chart, BACK is done. "Reset keystone" straightens the
 * picture again too.
 *
 * <p>Two ways to follow the keys: one step at a time between two reads, and keys that come meanwhile are lost; or, where a turn is
 * slow (the Play 6), the keys add up, the card shows at once where they lead, they go out in as few turns as possible, and the
 * vendor is read again 1.5 s after the last one.
 */
public final class RotatePanel extends Panel {
    static final String TAG = "LumenRotate";

    private static final float STEP = 0.5f;
    /** The largest turn at once that the clients let through: one step at a time, and where the keys add up. */
    private static final float TURN_MAX = 10f, SLOW_TURN_MAX = 45f;
    private static final long MIN_STEP_GAP_MS = 150;
    private static final long RESYNC_MS = 1_500;
    private static final long IDLE_MS = 60_000;
    /** The vendor went away before it was asked, or with the closing calls: nobody waits for it for ever. */
    private static final long START_MS = 6_000, LEAVE_MS = 10_000;

    private static final int WAIT = 0, READY = 1, FAILED = 2;

    /** A rotation read was refused in this process: the row stays hidden. */
    private static volatile boolean sUnsupported;

    private final Context app;
    private final PanelHost windows;
    private final CardVendor<RotateIo> vendor;
    /** The keys add up. */
    private final boolean slow;
    private final Runnable back;
    private volatile int state = WAIT;
    private volatile boolean inFlight, closed, leadsBack, active, moved;
    private volatile long lastStepAt;
    private volatile float min, max, cur, opened;
    /** {@link #slow}: what the main thread adds and the vendor's takes, under the lock: degrees still to send, positive = clockwise. */
    private final Object lock = new Object();
    private float pending;
    private boolean undo;
    private int gen;
    private TextView value, status;
    private EdgeFrameView frame;
    private View content;
    private final OkPress okPress = new OkPress();

    private RotatePanel(Context app, PanelHost windows, CardVendor<RotateIo> vendor, boolean slow, Runnable back) {
        this.app = app;
        this.windows = windows;
        this.vendor = vendor;
        this.slow = slow;
        this.back = back;
    }

    public static boolean isUnsupported() { return sUnsupported; }

    public static void markUnsupported(String why) {
        if (!sUnsupported) Log.w(TAG, "picture rotation hidden for this process: " + why);
        sUnsupported = true;
    }

    /** Main thread. {@code back} (may be null) runs after BACK and after a refusal. False: the card is not on screen, and a note says why. */
    public static boolean open(Context c, PanelHost windows, CardVendor<RotateIo> vendor, boolean slow, Runnable back) {
        Context app = c.getApplicationContext();
        RotatePanel p = new RotatePanel(app, windows, vendor, slow, back);
        int why = vendor.ready() ? EdgeGrid.taken() : R.string.rot_unavailable;
        if (why == 0 && !windows.show(p)) why = R.string.rot_unavailable;
        if (why != 0) {
            Log.w(TAG, "not opened: " + app.getResources().getResourceEntryName(why));
            windows.note(app.getString(why));
            return false;
        }
        GeometryOwner.opened(GeometryOwner.Tool.ROTATION, p);
        if (!vendor.run(p::enter)) p.fail(R.string.rot_unavailable, "not queued");
        Ui.main().postDelayed(() -> { if (p.state == WAIT) p.fail(R.string.rot_unavailable, "the vendor did not answer"); }, START_MS);
        return true;
    }

    // =================================================================== HAL thread

    private void enter(RotateIo io) {
        if (closed) { Log.i(TAG, "enter skipped: the card is already closed"); return; }
        try {
            int rule = io.refusal();
            if (rule != 0) {
                ui(() -> fail(rule, "refused by a rule of the stock"));
                return;
            }
            active = true;
            if (!io.open("rotate enter")) {
                active = false;
                ui(() -> fail(R.string.rot_unavailable, "open not delivered"));
                return;
            }
            float[] r = io.rotation();
            min = r[0];
            max = r[1];
            cur = opened = r[2];
            Log.i(TAG, "rotation from " + r[0] + " to " + r[1] + ", now " + r[2]);
            io.supported();
            state = READY;
            ui(this::render);
            if (closed) exitNow(io, "closed during enter");
        } catch (Throwable t) {
            Log.w(TAG, "enter failed: " + t);
            if (io.badReply(t)) markUnsupported("rotation: " + t.getMessage());
            exitNow(io, "enter failed");
            ui(() -> fail(R.string.rot_unavailable, "enter"));
        }
    }

    private void exitNow(RotateIo io, String who) {
        if (!active) return;
        active = false;
        if (!io.close(who, moved)) Log.w(TAG, who + ": a closing call is still owed");
    }

    /** One step towards {@code clockwise}, or (undo) back to the opening angle, between two fresh reads. */
    private void step(RotateIo io, Boolean clockwise) {
        try {
            if (state != READY || closed) return;
            float now = io.rotation()[2];
            boolean cw;
            float deg;
            if (clockwise == null) {                           // undo: one relative move back
                float diff = opened - now;
                if (Math.abs(diff) < 0.05f) return;
                cw = diff > 0;
                deg = Math.min(Math.abs(diff), TURN_MAX);
            } else {
                cw = clockwise;
                deg = STEP;
                float target = cw ? now + STEP : now - STEP;
                if (target > max + 0.01f || target < min - 0.01f) {
                    cur = now;
                    ui(() -> { render(); say(R.string.rot_limit); });
                    return;
                }
            }
            boolean ok = io.rotate(cw, deg);
            cur = io.rotation()[2];
            moved = true;
            Log.i(TAG, "turn(" + (cw ? 5 : 6) + ", " + deg + ") -> " + ok + ", now " + cur);
            ui(() -> { render(); if (!ok) say(R.string.rot_refused); });
        } catch (Throwable t) {
            Log.w(TAG, "step failed: " + t);
            ui(() -> say(R.string.rot_refused));
        } finally {
            lastStepAt = SystemClock.uptimeMillis();
            inFlight = false;
        }
    }

    /** {@link #slow}: sends what the keys queued, as few turns as possible, then lets the main thread re-read later. */
    private void drain(RotateIo io) {
        try {
            while (state == READY && !closed) {
                float deg;
                synchronized (lock) {
                    if (undo) { pending = opened - cur; undo = false; }
                    deg = Math.max(-SLOW_TURN_MAX, Math.min(SLOW_TURN_MAX, pending));
                    pending -= deg;
                }
                if (Math.abs(deg) < 0.05f) break;
                boolean cw = deg > 0;
                float abs = Math.abs(deg);
                boolean ok = io.rotate(cw, abs);
                moved = true;
                if (ok) cur = Math.max(min, Math.min(max, cur + (cw ? abs : -abs)));
                Log.i(TAG, "turn(" + (cw ? 5 : 6) + ", " + abs + ") -> " + ok + ", now " + cur);
                ui(() -> { render(); if (!ok) say(R.string.rot_refused); });
            }
        } catch (Throwable t) {
            Log.w(TAG, "step failed: " + t);
            ui(() -> say(R.string.rot_refused));
        } finally {
            inFlight = false;
            final int g = ++gen;
            Ui.main().postDelayed(() -> resync(g), RESYNC_MS);
        }
    }

    /** Main thread, 1.5 s after the last turn: one read, unless more steps came meanwhile. */
    private void resync(int g) {
        if (g != gen || inFlight || closed || state != READY) return;
        vendor.run(io -> {
            if (g != gen || inFlight || closed) return;
            try {
                cur = io.rotation()[2];
                ui(this::render);
            } catch (Throwable t) {
                Log.d(TAG, "re-read: " + t);
            }
        });
    }

    // =================================================================== keys and window (main thread)

    @Override
    protected long autoHideMs() { return vendor.closesIdle() ? IDLE_MS : 0; }

    /**
     * The remote's gear is this card's MENU: back to the start (stock RotateWind: MENU opens its side menu with the
     * reset); OK shows or hides the test chart. The shared tool rule (org.lumen.menu.KeyTools) hands a short press to
     * onKeyEvent as KEYCODE_MENU instead of opening the quick menu over the card.
     */
    @Override
    protected boolean takesMenuKey() { return true; }

    @Override
    protected boolean onKeyEvent(KeyEvent ev) {
        int code = ev.getKeyCode();
        if (OkPress.isOk(code)) {
            if (okPress.feed(ev.getAction(), ev.getRepeatCount(), ev.getDownTime(), ev.getEventTime(), ev.isCanceled()) == OkPress.SHORT && frame != null) frame.toggleChart();
            return true;
        }
        boolean ok = code == KeyEvent.KEYCODE_MENU;                // back to the start
        boolean left = code == KeyEvent.KEYCODE_DPAD_LEFT, right = code == KeyEvent.KEYCODE_DPAD_RIGHT;
        if (!ok && !left && !right) return code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN;
        if (ev.getAction() != KeyEvent.ACTION_DOWN || ev.getRepeatCount() > 0 && ok) return true;
        if (!slow) {
            if (state != READY || inFlight || SystemClock.uptimeMillis() - lastStepAt < MIN_STEP_GAP_MS) return true;
            inFlight = true;
            final Boolean cw = ok ? null : (Boolean) right;
            if (!vendor.run(io -> step(io, cw))) inFlight = false;
            return true;
        }
        if (state != READY) return true;
        synchronized (lock) {
            if (ok) {
                undo = true;
                pending = 0;
            } else {
                float target = cur + pending + (right ? STEP : -STEP);
                if (target > max + 0.01f || target < min - 0.01f) {
                    say(R.string.rot_limit);
                    return true;
                }
                pending += right ? STEP : -STEP;
            }
        }
        showTarget();
        if (!inFlight) {
            inFlight = true;
            if (!vendor.run(this::drain)) inFlight = false;
        }
        return true;
    }

    /** {@link #slow}: the angle the queued steps lead to, shown at once (the projector catches up). */
    private void showTarget() {
        if (value == null) return;
        float t;
        synchronized (lock) { t = undo ? opened : cur + pending; }
        float a = Math.round(t * 10f) / 10f;
        value.setText(String.format(Locale.ROOT, "%+.1f°", a == 0f ? 0f : a));
        status.setText("");
    }

    @Override
    protected boolean onBack() {
        leadsBack = true;
        return false;
    }

    @Override
    protected void onDismissed() {
        closed = true;
        Runnable left = () -> GeometryOwner.closed(this);
        boolean queued = vendor.run(io -> {
            try {
                exitNow(io, "rotate close");
            } finally {
                left.run();
            }
        });
        if (queued) Ui.main().postDelayed(left, LEAVE_MS);
        else left.run();
        if (leadsBack && back != null) back.run();
    }

    /** The card closes and says why, once. */
    private void fail(int text, String why) {
        if (state == FAILED || !isShowing()) return;
        Log.w(TAG, "unavailable: " + why);
        state = FAILED;
        leadsBack = true;
        windows.note(app.getString(text));
        windows.dismiss(this);
    }

    @Override
    protected void onShown(View root) {
        super.onShown(root);
        content.requestFocus();
    }

    @Override
    protected WindowManager.LayoutParams onCreateLayoutParams(Context c) {
        return EdgeGrid.fullscreen(c, TAG);
    }

    @Override
    protected View onCreateView(Context c) {
        FrameLayout root = new FrameLayout(c);
        root.setFocusableInTouchMode(true);                                   // the activity host gives the keys to a view with the focus
        root.setDefaultFocusHighlightEnabled(false);
        content = root;
        frame = new EdgeFrameView(c, EdgeFrame.FRAME).withChart();
        root.addView(frame, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout card = EdgeGrid.card(c);
        card.addView(EdgeGrid.text(c, c.getString(R.string.lumen_picture_rotation), Text.TITLE_PANEL.size, PanelTheme.TEXT));
        value = EdgeGrid.text(c, c.getString(R.string.lumen_preparing), Text.DISPLAY.size, PanelTheme.TEXT);
        card.addView(value);
        card.addView(EdgeGrid.text(c, c.getString(R.string.rot_hint), Text.HINT.size, PanelTheme.TEXT_DIM));
        card.addView(EdgeGrid.text(c, c.getString(R.string.lumen_focus_chart_hint), Text.HINT.size, PanelTheme.TEXT_DIM));
        status = EdgeGrid.text(c, "", Text.HINT.size, PanelTheme.TEXT_DIM);
        card.addView(status);
        root.addView(card, new FrameLayout.LayoutParams(PanelTheme.px(c, 900), ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER));
        render();                                                  // the window came back
        return root;
    }

    private void render() {
        if (value == null || state != READY) return;
        float a = Math.round(cur * 10f) / 10f;
        value.setText(String.format(Locale.ROOT, "%+.1f°", a == 0f ? 0f : a));
        status.setText("");
    }

    private void say(int res) {
        if (status != null) status.setText(app.getString(res));
    }

    private static void ui(Runnable r) { Ui.main().post(r); }
}
