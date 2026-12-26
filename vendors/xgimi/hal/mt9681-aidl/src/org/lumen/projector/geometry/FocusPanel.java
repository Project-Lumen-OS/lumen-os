// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.geometry;

import android.content.Context;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;

import org.lumen.projector.eye.EyeCover;
import org.lumen.projector.model.Unit;
import org.lumen.projector.panel.FocusCard;
import org.lumen.projector.panel.MenuHost;
import org.lumen.projector.panel.QuickPanel;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.projector.ui.Panel;
import org.lumen.projector.ui.PanelHost;
import org.lumen.projector.ui.Stay;

/**
 * The manual focus of the MT9681 family ({@link FocusCard}) in the window of the menu, an activity, so the cover of the eye protection
 * always stays above it. The remote's manual focus key, its focus left and right keys, the menu's row, the autofocus card and Lumen
 * Setup open it, with manualFocus(17) as the stock SystemUI FocusAdjust. A window that takes the keys stops the lens at once. The
 * remote's focus key only closes it ({@link #closeOnFocusKey}), BACK does so when it goes up, and a menu that was on screen is back
 * then. All motor work goes through Focuser. Main thread.
 */
public final class FocusPanel extends Panel {
    /** The one on screen, or on its way. */
    private static FocusPanel sOpen;

    private final PanelHost windows;
    /** Brings the menu back after BACK, or whenever this closes by itself if the menu was only in the way ({@link #over}). */
    private final Runnable back;
    private final boolean over;
    private FocusCard card;
    private boolean leadsBack;

    private FocusPanel(PanelHost windows, Runnable back, boolean over) {
        this.windows = windows;
        this.back = back;
        this.over = over;
    }

    /**
     * True: it is on screen, or will be. Not while the cover of the eye protection or an unknown app is in front, nor while an auto
     * keystone or a moving lens has the motors (a note says so). {@code back}: the way to the row of the menu that asked, or null.
     */
    public static boolean open(Context c, Runnable back) {
        Context app = c.getApplicationContext();
        if (!Unit.known() || !EyeCover.allows(app, "manual focus")) return false;
        if (isOpen()) return true;
        if (Mt9681Card.refused(app)) return false;
        PanelHost windows = MenuHost.host(app);
        FocusPanel p = new FocusPanel(windows, back != null ? back : QuickPanel.restorer(), back == null);
        if (!windows.show(p)) return false;
        sOpen = p;
        GeometryOwner.opened(GeometryOwner.Tool.FOCUS, p);
        Focuser.enter();
        return true;
    }

    public static boolean isOpen() { return sOpen != null && sOpen.isShowing(); }

    /** The remote's focus key: the stock FocusAdjust hides on it (2099 / 210) and takes it. False: it was not open, the key is an auto focus. */
    public static boolean closeOnFocusKey() { return close("focus key: manual focus closed, no auto focus"); }

    /** The vendor's autofocus starts: the stock FocusUIV2 closes the manual focus. */
    public static void closeForAutofocus() { close("autofocus started: manual focus closed"); }

    private static boolean close(String why) {
        if (!isOpen()) return false;
        Log.i(Unit.TAG, why);
        sOpen.leave();
        return true;
    }

    private void leave() {
        Focuser.stop();
        leadsBack |= over;
        windows.dismiss(this);
    }

    @Override protected View onCreateView(Context c) {
        card = new FocusCard(c, Focuser.LENS);
        return card.view();
    }

    @Override protected WindowManager.LayoutParams onCreateLayoutParams(Context c) { return OverlayHost.fullscreenParams(); }

    @Override protected Stay stay() { return Stay.OPEN; }

    @Override protected void onShown(View root) { card.view().requestFocus(); }

    @Override protected void animateOut(View root, Runnable end) { end.run(); }

    @Override protected boolean takesMenuKey() { return true; }

    /** As every other key. */
    @Override protected void onMenuHeld() { leave(); }

    @Override protected void onFocus(boolean has) { if (!has) Focuser.stop(); }

    @Override protected boolean onKeyEvent(KeyEvent ev) {
        if (ev.getKeyCode() == KeyEvent.KEYCODE_BACK) return false;                 // the window closes it when the key goes up, as the stock
        FocusCard.Answer a = card.key(ev);
        if (a == FocusCard.Answer.CLOSES) leave();
        return a != FocusCard.Answer.PASSES;
    }

    @Override protected boolean onBack() {
        leadsBack = true;
        return false;
    }

    @Override protected void onDismissed() {
        Focuser.stop();
        Focuser.run("closed", () -> GeometryOwner.closed(this));
        if (sOpen == this) sOpen = null;
        if (leadsBack && back != null) back.run();
    }
}
