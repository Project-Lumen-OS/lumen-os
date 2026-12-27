// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;

import org.lumen.menu.OkPress;
import org.lumen.menu.PictureSpot;
import org.lumen.projector.R;
import org.lumen.projector.Ui;
import org.lumen.projector.geometry.CardVendor;
import org.lumen.projector.geometry.GeometryOwner;
import org.lumen.projector.geometry.LensSpot;
import org.lumen.projector.geometry.ShiftIo;
import org.lumen.projector.geometry.Way;
import org.lumen.projector.geometry.ZoomIo;
import org.lumen.projector.geometry.ZoomSession;
import org.lumen.projector.geometry.ZoomSession.Due;
import org.lumen.projector.geometry.ZoomSession.State;
import org.lumen.projector.geometry.ZoomSession.Why;
import org.lumen.projector.ui.Panel;
import org.lumen.projector.ui.PanelHost;
import org.lumen.projector.ui.PanelTheme;
import org.lumen.projector.ui.Stay;

/**
 * Zoom and shift, one screen for every projector: {@link ZoomSession} works, {@link ZoomStage} draws, {@link ZoomKind} says what the
 * projector has, and the windows are those of the shared menu ({@link PanelHost}: an overlay or an activity).
 *
 * <p>Keys: on the page of the size RIGHT and UP make the picture bigger, LEFT and DOWN smaller; on the other page the arrows move it. A
 * held OK turns the page, OK shows the test chart, a held gear resets or does what the kind says ({@link ZoomKind.Gear}), and a short one
 * switches the small steps where the lens moves the picture. BACK leads back to the menu.
 */
public final class ZoomPanel extends Panel implements ZoomSession.Card {
    private static final String TAG = "LumenZoom";
    /** The vendor went away before it was asked, or with the closing calls: nobody waits for it for ever. */
    private static final long START_MS = 6_000, LEAVE_MS = 10_000;
    /** What the stock's screens take beside the arrows and the volume keys. */
    private static final int LEFT_TOO = KeyEvent.KEYCODE_NUMPAD_5, RIGHT_TOO = KeyEvent.KEYCODE_NUMPAD_9, SMALLER_TOO = KeyEvent.KEYCODE_NUMPAD_4,
            BIGGER_TOO = KeyEvent.KEYCODE_NUMPAD_6;

    private final Context app;
    private final PanelHost windows;
    private final ZoomKind kind;
    private final boolean closesIdle;
    private final Runnable back;
    private final ZoomSession session;
    private final OkPress ok = new OkPress();
    private final Runnable look = () -> due(Due.LOOK), rest = () -> due(Due.REST);
    private ZoomStage stage;
    private PictureSpot picture;
    private boolean asks, leadsBack, refused;

    private ZoomPanel(Context app, PanelHost windows, CardVendor<ZoomIo> vendor, ZoomKind kind, Runnable back) {
        this.app = app;
        this.windows = windows;
        this.kind = kind;
        this.closesIdle = vendor.closesIdle();
        this.back = back;
        this.session = new ZoomSession(vendor, kind.sizes(), kind.shift(), this, SystemClock::uptimeMillis, SystemClock::sleep, line -> Log.i(TAG, line));
    }

    /** Main thread. {@code back} (may be null) runs after BACK and after a refusal. False: the screen is not up, and a note says why. */
    public static boolean open(Context c, PanelHost windows, CardVendor<ZoomIo> vendor, ZoomKind kind, Runnable back) {
        Context app = c.getApplicationContext();
        ZoomPanel p = new ZoomPanel(app, windows, vendor, kind, back);
        int why = vendor.ready() ? EdgeGrid.taken() : R.string.lumen_zoom_and_shift_is_not;
        if (why == 0 && !windows.show(p)) why = R.string.lumen_zoom_and_shift_is_not;
        if (why != 0) {
            p.note(why, false);
            return false;
        }
        GeometryOwner.opened(kind.sizes() ? GeometryOwner.Tool.ZOOM : GeometryOwner.Tool.SHIFT, p);
        kind.remote(true);
        if (!p.session.start()) p.leave(R.string.lumen_zoom_and_shift_is_not, false);
        Ui.main().postDelayed(() -> { if (p.session.state() == State.WAITS) p.leave(R.string.lumen_zoom_and_shift_is_not, false); }, START_MS);
        return true;
    }

    private void note(int why, boolean rule) {
        Log.w(TAG, "not available: " + app.getResources().getResourceEntryName(why));
        if (rule) windows.note(app.getString(kind.title()), app.getString(why));
        else windows.note(app.getString(why));
    }

    /** The screen closes and says why, once. */
    private void leave(int why, boolean rule) {
        if (refused || !isShowing()) return;
        refused = leadsBack = true;
        note(why, rule);
        windows.dismiss(this);
    }

    // ------------------------------------------------------------------ the session, on the vendor's thread

    @Override public void changed() { Ui.main().post(this::redraw); }

    @Override public void refused(Why why, int rule) {
        int text = rule != 0 ? rule : why == Why.KEYSTONE_RUNS ? R.string.lumen_auto_keystone_is_running_try
                : why == Why.LENS_LOST ? R.string.lumen_the_projector_did_not_move : R.string.lumen_zoom_and_shift_is_not;
        Ui.main().post(() -> leave(text, rule != 0));
    }

    @Override public void later(Due due, long ms) {
        Runnable what = due == Due.LOOK ? look : rest;
        Ui.main().removeCallbacks(what);
        Ui.main().postDelayed(what, ms);
    }

    private void due(Due what) { if (isShowing()) session.due(what); }

    // ------------------------------------------------------------------ keys

    @Override protected boolean takesMenuKey() { return true; }

    @Override protected void onMenuHeld() {
        switch (kind.gear()) {
            case RESETS:
                session.key();
                session.reset();
                break;
            case ASKS: if (!asks && session.state() == State.READY) question(false); break;
            default: session.stop(); break;
        }
    }

    @Override protected boolean onKeyEvent(KeyEvent ev) {
        int code = ev.getKeyCode();
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) return false;
        if (OkPress.isOk(code)) { okKey(ev); return true; }
        boolean down = ev.getAction() == KeyEvent.ACTION_DOWN, up = ev.getAction() == KeyEvent.ACTION_UP, first = down && ev.getRepeatCount() == 0;
        if (code == KeyEvent.KEYCODE_MENU) {
            if (up && !ev.isCanceled()) shortGear();
            return true;
        }
        int size = kind.volumeSizes() ? volume(code) : 0;
        Way way = way(code);
        if (size == 0 && way == null) return false;
        if (asks) return true;
        if (first) session.key();
        // without a key of its own the size has the arrows of its page
        if (!kind.volumeSizes() && !session.position()) size = way == Way.LEFT || way == Way.DOWN ? 1 : -1;
        if (size != 0 && down) session.size(size);
        else if (size != 0 && up) session.sizeUp();
        else if (down) session.shift(way, !first);
        else if (up) session.release(way);
        return true;
    }

    private void okKey(KeyEvent ev) {
        int press = ok.feed(ev.getAction(), ev.getRepeatCount(), ev.getDownTime(), ev.getEventTime(), ev.isCanceled());
        if (press == OkPress.SHORT && asks) question(true);
        else if (press == OkPress.SHORT) stage.toggleChart();
        else if (press == OkPress.HOLD && !asks && !kind.volumeSizes()) session.turn();
    }

    /** -1 for a key that makes the picture bigger, 1 for smaller, 0 for any other. */
    private static int volume(int code) {
        return switch (code) {
            case KeyEvent.KEYCODE_VOLUME_UP, BIGGER_TOO -> -1;
            case KeyEvent.KEYCODE_VOLUME_DOWN, SMALLER_TOO -> 1;
            default -> 0;
        };
    }

    private static Way way(int code) {
        return switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP -> Way.UP;
            case KeyEvent.KEYCODE_DPAD_DOWN -> Way.DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT, LEFT_TOO -> Way.LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT, RIGHT_TOO -> Way.RIGHT;
            default -> null;
        };
    }

    private void shortGear() {
        if (asks) question(false);
        else if (kind.gear() == ZoomKind.Gear.STOPS) session.stop();
        else if (session.position()) session.toggleFine();
        redraw();
    }

    /** The question of the reset comes up, or goes; {@code yes}: with the reset. */
    private void question(boolean yes) {
        asks = !asks;
        if (yes) session.reset();
        redraw();
    }

    @Override protected boolean onBack() {
        if (asks) {
            question(false);
            return true;
        }
        leadsBack = true;
        return false;
    }

    @Override protected void onFocus(boolean has) { if (!has) session.stop(); }

    // ------------------------------------------------------------------ the window

    @Override protected Stay stay() { return closesIdle ? Stay.ADJUSTMENT : Stay.OPEN; }

    /** The edge of the window is the edge of the picture on the wall, so it has to have every pixel of the display. */
    @Override protected WindowManager.LayoutParams onCreateLayoutParams(Context c) { return EdgeGrid.fullscreen(c, TAG); }

    @Override protected View onCreateView(Context c) {
        boolean moves = kind.shift() != ShiftIo.Kind.NONE;
        stage = new ZoomStage(c, !kind.sizes() ? ZoomStage.Pages.POSITION : !moves ? ZoomStage.Pages.SIZE
                : kind.volumeSizes() ? ZoomStage.Pages.BOTH : ZoomStage.Pages.TABS);
        stage.setFocusableInTouchMode(true);                              // the activity host gives the keys to a view with the focus
        stage.setDefaultFocusHighlightEnabled(false);
        stage.resets(kind.gear() != ZoomKind.Gear.STOPS);
        if (kind.shift() == ShiftIo.Kind.LENS) stage.lens(LensSpot.UNKNOWN);
        picture = null;
        redraw();
        return stage;
    }

    /** What the session knows now. */
    private void redraw() {
        if (stage == null) return;
        if (session.state() == State.READY) {
            ZoomIo.Size s = session.size();
            if (s != null) {
                int last = s.dial.last(), at = Math.min(s.at, last);
                stage.scale(s.dial.limit(), s.dial.opticalLast(), last, s.ratio, s.limitRatio);
                stage.zoom(at, last, s.dial.isDigital(at));
            }
            if (kind.sizes()) stage.sizes(s != null);
            if (session.lens() != null) stage.lens(session.lens());
            if (session.picture() != picture) stage.picture(picture = session.picture());
            stage.page(session.position());
        }
        int line = kind.shiftLine(session.fine());
        stage.positionText(app.getString(kind.shiftTitle()), line == 0 ? "" : app.getString(line));
        stage.ask(asks);
        int says = text(session.says());
        stage.status(says == 0 ? "" : app.getString(says));
    }

    private int text(ShiftIo.Says says) {
        return switch (says) {
            case WAIT -> R.string.lumen_preparing;
            case BIGGEST -> R.string.lumen_this_is_the_biggest_picture;
            case SMALLEST -> R.string.lumen_this_is_the_smallest_picture;
            case EDGE -> R.string.lumen_the_picture_is_at_the;
            case REFUSED -> R.string.lumen_the_projector_did_not_move;
            case MOVES -> R.string.lumen_the_lens_is_moving;
            case NO_SIZES -> R.string.lumen_zoom_and_shift_is_not;
            default -> kind.text(says);
        };
    }

    @Override protected void onShown(View root) {
        stage.requestFocus();
        root.setAlpha(0f);
        root.animate().alpha(1f).setDuration(PanelTheme.PANEL_FADE_MS).start();
    }

    @Override protected void animateOut(View root, Runnable end) {
        root.animate().cancel();
        root.animate().alpha(0f).setDuration(PanelTheme.PANEL_EXIT_MS).withEndAction(end).start();
    }

    @Override protected void onDismissed() {
        Ui.main().removeCallbacks(look);
        Ui.main().removeCallbacks(rest);
        kind.remote(false);
        session.close(() -> {
            GeometryOwner.closed(this);
            if (kind.menuWaits()) Ui.main().post(this::lead);
        });
        Ui.main().postDelayed(() -> GeometryOwner.closed(this), LEAVE_MS);
        if (!kind.menuWaits()) lead();
    }

    private void lead() { if (leadsBack && back != null) kind.back(back); }
}
