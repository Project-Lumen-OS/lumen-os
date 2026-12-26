// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;

import org.lumen.menu.OkPress;
import org.lumen.projector.R;
import org.lumen.projector.Ui;
import org.lumen.projector.geometry.CardVendor;
import org.lumen.projector.geometry.CornerSession;
import org.lumen.projector.geometry.CornerSession.State;
import org.lumen.projector.geometry.CornerSession.Why;
import org.lumen.projector.geometry.CornersIo;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.geometry.Way;
import org.lumen.projector.ui.Panel;
import org.lumen.projector.ui.PanelHost;
import org.lumen.projector.ui.PanelTheme;
import org.lumen.projector.ui.Stay;

/**
 * The manual keystone by four corners, one card for every projector: {@link CornerSession} moves the corners, {@link CornerView}
 * draws them, the windows are those of the shared menu ({@link PanelHost}: an overlay or an activity).
 *
 * <p>The keys are the same everywhere: the arrows move the chosen corner, faster while they are held; OK takes the next corner,
 * a held OK moves by single pixels from then on, or by the stock's step again; the gear shows the next view, a held gear takes
 * the correction away. BACK saves and leaves, as do HOME, sleep and two minutes without a key.
 */
public final class CornerPanel extends Panel implements CornerSession.Card {
    private static final String TAG = "LumenCorners";
    private static final long SAME_NOTE_MS = 2_000;
    /** The vendor went away before it was asked: the card must not wait for ever. */
    private static final long START_MS = 6_000;
    /** The same for the closing calls: the motors are free again after it. */
    private static final long LEAVE_MS = 10_000;

    private final Context app;
    private final PanelHost windows;
    private final boolean closesIdle;
    private final int title;
    private final Runnable back;
    private final CornerSession session;
    private final OkPress ok = new OkPress();
    private CornerView view;
    private CornerView.Look look = CornerView.Look.GRID;
    private boolean leadsBack, refused;
    private long notedAt;

    private CornerPanel(Context app, PanelHost windows, CardVendor<CornersIo> vendor, int title, Runnable back) {
        this.app = app;
        this.windows = windows;
        this.closesIdle = vendor.closesIdle();
        this.title = title;
        this.back = back;
        this.session = new CornerSession(vendor, this, SystemClock::uptimeMillis, SystemClock::sleep, line -> Log.i(TAG, line));
    }

    /**
     * Main thread. {@code title} is the name that the stock gives the page. {@code back} (may be null) runs after BACK and after
     * a refusal. False: the card is not on screen, and a note says why.
     */
    public static boolean open(Context c, PanelHost windows, CardVendor<CornersIo> vendor, int title, Runnable back) {
        Context app = c.getApplicationContext();
        int why = !vendor.ready() ? R.string.corners_not_ready : EdgeGrid.taken();
        CornerPanel p = new CornerPanel(app, windows, vendor, title, back);
        if (why == 0 && !windows.show(p)) why = R.string.corners_no_window;
        if (why != 0) {
            p.unavailable(why);
            return false;
        }
        GeometryOwner.opened(GeometryOwner.Tool.CORNERS, p);
        if (!p.session.start()) p.leave(R.string.corners_not_ready);
        Ui.main().postDelayed(() -> { if (p.session.state() == State.WAITS) p.leave(R.string.corners_not_ready); }, START_MS);
        return true;
    }

    private void unavailable(int why) {
        Log.w(TAG, "not available: " + app.getResources().getResourceEntryName(why));
        windows.note(app.getString(R.string.corners_unavailable), app.getString(why));
    }

    /** The card closes and says why, once. */
    private void leave(int why) {
        if (refused || !isShowing()) return;
        refused = leadsBack = true;
        unavailable(why);
        windows.dismiss(this);
    }

    // ------------------------------------------------------------------ the session, on the vendor's thread

    @Override public void changed() { Ui.main().post(this::redraw); }

    @Override public void refused(Why why, int rule) { Ui.main().post(() -> leave(rule != 0 ? rule : text(why))); }

    @Override public void failed(Why why) { Ui.main().post(() -> unavailable(text(why))); }

    @Override public void resetFirst(Why why) {
        Ui.main().post(() -> { if (isShowing()) windows.note(app.getString(text(why)), app.getString(R.string.corners_reset_first)); });
    }

    @Override public void limit() { Ui.main().post(() -> hint(R.string.corners_limit, 0)); }

    @Override public void reset() { Ui.main().post(() -> windows.note(app.getString(R.string.lumen_keystone_reset_done))); }

    @Override public void saved() { Ui.main().post(() -> windows.note(app.getString(R.string.corners_saved))); }

    private static int text(Why why) {
        switch (why) {
            case KEYSTONE_RUNS: return R.string.lumen_auto_keystone_is_running_try;
            case NO_CORNERS: return R.string.corners_not_read;
            case OUTSIDE: return R.string.corners_outside;
            case WRONG_ORDER: return R.string.corners_wrong_order;
            case OUT_OF_REACH: return R.string.corners_out_of_reach;
            case CHECK_REFUSES: return R.string.corners_check_refuses;
            case NOT_APPLIED: return R.string.corners_not_applied;
            default: return R.string.corners_no_answer;
        }
    }

    // ------------------------------------------------------------------ keys

    @Override protected boolean takesMenuKey() { return true; }

    @Override protected void onMenuHeld() {
        session.key();
        session.reset();
    }

    @Override protected boolean onKeyEvent(KeyEvent ev) {
        int code = ev.getKeyCode();
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) return false;
        boolean down = ev.getAction() == KeyEvent.ACTION_DOWN, first = down && ev.getRepeatCount() == 0;
        if (first) session.key();
        if (OkPress.isOk(code)) {
            int press = ok.feed(ev.getAction(), ev.getRepeatCount(), ev.getDownTime(), ev.getEventTime(), ev.isCanceled());
            if (press == OkPress.HOLD) session.togglePixelSteps();
            else if (press == OkPress.SHORT) session.nextCorner();
            redraw();
            return true;
        }
        if (code == KeyEvent.KEYCODE_MENU) {
            if (first) {
                look = look.next();
                redraw();
            }
            return true;
        }
        Way way = way(code);
        if (way == null) return false;
        if (down) move(way, ev.getRepeatCount());
        return true;
    }

    private static Way way(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP: return Way.UP;
            case KeyEvent.KEYCODE_DPAD_DOWN: return Way.DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT: return Way.LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return Way.RIGHT;
            default: return null;
        }
    }

    private void move(Way way, int repeat) {
        if (session.state() == State.RESET_FIRST) hint(R.string.corners_reset_needed, R.string.corners_reset_first);
        else if (!session.move(way, repeat)) hint(R.string.corners_limit, 0);
        redraw();
    }

    /** What a held key would say again and again. */
    private void hint(int head, int text) {
        long now = SystemClock.uptimeMillis();
        if (notedAt != 0 && now - notedAt < SAME_NOTE_MS) return;
        notedAt = now;
        if (text == 0) windows.note(app.getString(head));
        else windows.note(app.getString(head), app.getString(text));
    }

    private void redraw() { if (view != null) view.show(look); }

    // ------------------------------------------------------------------ the window

    @Override protected Stay stay() { return closesIdle ? Stay.CORNERS : Stay.OPEN; }

    @Override protected boolean onBack() {
        leadsBack = true;
        return false;
    }

    /** The edge of the window is the edge of the picture on the wall, so it has to have every pixel of the display. */
    @Override protected WindowManager.LayoutParams onCreateLayoutParams(Context c) { return EdgeGrid.fullscreen(c, TAG); }

    @Override protected View onCreateView(Context c) {
        view = new CornerView(c, title, session);
        view.show(look);
        return view;
    }

    @Override protected void onShown(View root) {
        view.requestFocus();
        root.setAlpha(0f);
        root.animate().alpha(1f).setDuration(PanelTheme.PANEL_FADE_MS).start();
    }

    @Override protected void animateOut(View root, Runnable end) {
        root.animate().cancel();
        root.animate().alpha(0f).setDuration(PanelTheme.PANEL_EXIT_MS).withEndAction(end).start();
    }

    @Override protected void onDismissed() {
        session.close(() -> GeometryOwner.closed(this));
        Ui.main().postDelayed(() -> GeometryOwner.closed(this), LEAVE_MS);
        if (leadsBack && back != null) back.run();
    }
}
