// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ui;

import android.content.Context;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;

import org.lumen.menu.KeyTools;
import org.lumen.remote.keys.KeyHook;

/**
 * A Lumen tool screen of the overlay host's apps (Z9X, RS 20, HB, Play 6: the manual focus) that owns the remote while
 * it is on screen: one full-screen focusable overlay window of the persistent process ({@link OverlayHost#addTool}),
 * never an activity. Stock shows the same screen as a window (Z9X HB SystemUI FocusAdjust adds its view with
 * WindowManager.addView, type 2010, no activity: G0148 SystemUI_release_838), so the app in front, a player, stays
 * resumed and only loses the window focus, as under a menu panel. As an activity the tool paused the player and
 * resumed it on close: VK paused and played again (a user report, 12-07 18:46:17 / 18:46:33), DRM Play Lite restarted its
 * stream when manual focus closed.
 *
 * <p>It joins org.lumen.menu.KeyTools as a ToolActivity does: in front as soon as its window is added (a menu panel
 * on screen steps aside, so this window has the keys), gone when it closes (that panel is back on the same page and
 * row). It closes by {@link #close} (its own keys), on HOME, recents or the assistant and on screen off (the overlay
 * host, where a tool activity closed at onPause). A window shown over it takes the keys while it is up and gives them
 * back, as it did over the tool activity. Every key reaches {@link #onKey} first. Main thread only.
 */
public abstract class ToolWindow implements KeyTools.Tool {
    private static final String TAG = "LumenTool";

    private OverlayHost host;
    private Root root;
    private boolean open;

    /** The content, full screen; {@code app} is the application context. */
    protected abstract View onCreateView(Context app);

    /** The window's parameters before it is added (OverlayHost.fullscreenParams): extra flags, its animation. */
    protected void onLayoutParams(WindowManager.LayoutParams lp) { }

    /** On screen and in front (the motor's manual mode). False closes the tool again at once. */
    protected boolean onOpened() { return true; }

    /** Leaving the front, before its window goes (the motor leaves the manual mode). */
    protected void onClosed() { }

    /** Every key of the window before its views. True = consumed. */
    protected boolean onKey(KeyEvent ev) { return false; }

    /** The window got or lost the key focus (a moving lens stops on a loss). */
    protected void onFocus(boolean has) { }

    public final boolean isOpen() { return open; }

    public final View rootView() { return root; }

    /** Puts the tool on screen above the app in front, which is never paused. False when no window could be added. */
    public final boolean show(Context c) {
        if (open) return true;
        Context app = c.getApplicationContext();
        OverlayHost h = OverlayHost.get(app);
        Root r = new Root(app);
        r.addView(onCreateView(app), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        WindowManager.LayoutParams lp = OverlayHost.fullscreenParams();
        onLayoutParams(lp);
        if (!h.addTool(this, r, lp)) return false;
        host = h;
        root = r;
        open = true;
        KeyHook.front(this, true);        // a Lumen screen in front: no developer overlay takes the keys under it
        KeyTools.shown(this);             // the menu panel on screen steps aside: the keys are this window's
        boolean on;
        try {
            on = onOpened();
        } catch (Throwable t) {
            Log.e(TAG, "onOpened " + getClass().getSimpleName(), t);
            on = false;
        }
        if (!on) close();
        return on;
    }

    /** Closes the tool: it leaves the front, the menu that stepped aside is back, the window goes. Safe twice. */
    public final void close() {
        if (!open) return;
        open = false;
        try {
            onClosed();
        } catch (Throwable t) {
            Log.w(TAG, "onClosed " + getClass().getSimpleName() + ": " + t);
        }
        KeyTools.gone(this);
        KeyHook.front(this, false);
        Root r = root;
        root = null;
        if (host != null && r != null) host.removeTool(this, r);
    }

    /** The window's root: the keys go to the tool first, the window focus to the tool and to KeyHook. */
    private final class Root extends FrameLayout {
        Root(Context c) {
            super(c);
        }

        @Override
        public boolean dispatchKeyEvent(KeyEvent ev) {
            if (open && onKey(ev)) return true;
            return super.dispatchKeyEvent(ev);
        }

        @Override
        public void onWindowFocusChanged(boolean hasFocus) {
            super.onWindowFocusChanged(hasFocus);
            KeyHook.windowFocus(this, hasFocus);
            if (open) onFocus(hasFocus);
        }

        @Override
        protected void onDetachedFromWindow() {
            KeyHook.windowFocus(this, false);
            super.onDetachedFromWindow();
        }
    }
}
