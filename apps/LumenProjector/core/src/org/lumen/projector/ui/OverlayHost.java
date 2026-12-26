// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ui;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;

import org.lumen.menu.KeyTools;
import org.lumen.remote.keys.KeyHook;
import org.lumen.ui.theme.Overlays;

import java.util.ArrayList;

/**
 * Adds and removes the app's overlay windows from the persistent process (no Activity, so the app
 * underneath - video, HDMI TvView - is never paused; it only loses window focus).
 *
 * Window type TYPE_APPLICATION_OVERLAY (2038). The app holds SYSTEM_ALERT_WINDOW (appop granted,
 * live dumpsys) and INTERNAL_SYSTEM_WINDOW (signature, platform key), which keeps our windows visible
 * when another app sets HIDE_NON_SYSTEM_OVERLAY_WINDOWS (Lineage WindowState
 * setForceHideNonSystemOverlayWindowIfNeeded skips sessions that may add internal system windows).
 * A focusable window that belongs to no activity takes key focus
 * (DisplayContent.mFindFocusedWindow).
 *
 * Two kinds of windows:
 *  - {@link Panel}: focusable, D-pad driven, ONE at a time, auto-hide timer reset by every key,
 *    BACK goes up / closes, closed on HOME/assistant (ACTION_CLOSE_SYSTEM_DIALOGS), screen off and
 *    focus loss. Media keys pressed while a panel has focus are forwarded to the active media
 *    session (AudioManager.dispatchMediaKeyEvent), because a bare WindowManager view has no
 *    PhoneFallbackEventHandler. Volume keys never reach us on TV (PhoneWindowManager routes them).
 *  - static windows ({@link #addStatic}): non-focusable full-screen or small windows owned by a
 *    module (AK overlay, notification card, eye-protection layer). The module adds/removes them.
 *
 * Tool screens (org.lumen.menu.KeyTools, every projector app): while a tool screen is in front the panel on screen
 * steps aside ({@link #aside}), and the remote's menu key goes to a tool panel ({@link #menuKey}). The manual focus of
 * these apps is a {@link ToolWindow}: one focusable full-screen window of this host ({@link #addTool}), above the panel
 * that stepped aside, closed with the panels on HOME, recents, the assistant and screen off; never an activity, so the
 * player under it is never paused (stock SystemUI FocusAdjust is a window too).
 *
 * Main thread only (every public method checks and re-posts if needed where noted).
 */
public final class OverlayHost implements KeyTools.Host {
    private static final String TAG = "LumenOverlay";
    /** A panel back from aside that has not got the window focus again by then closes (another window keeps it). */
    static final long BACK_FOCUS_MS = 1_000;
    private static OverlayHost sInstance;

    private final Context app;
    private final WindowManager wm;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ArrayList<View> statics = new ArrayList<>();
    private Panel current;
    /** The panel that stepped aside for a tool screen (not focusable, not drawn, timer waiting), null when none. */
    private Panel aside;
    /** Its window flags before it stepped aside. */
    private int asideFlags;
    /** The tool window on screen (ToolWindow: the manual focus), null when none. */
    private ToolWindow tool;
    /** Who follows what is in front of the picture ({@link #watchFront}). */
    private final ArrayList<Runnable> fronts = new ArrayList<>();
    private final Runnable autoHide = () -> {
        Panel p = current;
        if (p != null) {
            Log.i(TAG, "auto-hide " + p.getClass().getSimpleName());
            dismiss(p, true);
        }
    };

    public static synchronized OverlayHost get(Context c) {
        if (sInstance == null) sInstance = new OverlayHost(c.getApplicationContext());
        return sInstance;
    }

    private OverlayHost(Context app) {
        this.app = app;
        this.wm = app.getSystemService(WindowManager.class);
        KeyTools.addHost(this);
        try {
            BroadcastReceiver close = new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) {
                    onCloseSystemDialogs(i.getStringExtra("reason"));
                }
            };
            app.registerReceiver(close, new IntentFilter(Intent.ACTION_CLOSE_SYSTEM_DIALOGS),
                    Context.RECEIVER_EXPORTED);
        } catch (Throwable t) {
            Log.w(TAG, "close-dialogs receiver: " + t);
        }
    }

    public Context context() { return app; }

    /**
     * ACTION_CLOSE_SYSTEM_DIALOGS ("homekey", "recentapps", "assist"; our own Notify card never sends it): the panels
     * close, and the tool window, as a tool activity closed when HOME took the front. Main thread.
     */
    void onCloseSystemDialogs(String reason) {
        if (current != null || tool != null) Log.i(TAG, "close system dialogs (" + reason + ")");
        if (current != null) dismissAll(false);
        closeTool();
    }

    // ================================================================== layout params
    private static final int FLAGS = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;

    /** A panel window: takes D-pad focus, touches only on its own area (lumen-ui Overlays.panel). */
    public static WindowManager.LayoutParams params(int w, int h, int gravity) {
        return placed(Overlays.panel(w, h, FLAGS), gravity);
    }

    /**
     * A window that never takes keys or touches (notification card, AK overlay): keys keep going to the app below,
     * drawn at full colour as a trusted overlay (lumen-ui Overlays.passive; an untrusted one is dimmed to 0.8).
     */
    public static WindowManager.LayoutParams passive(Context c, int w, int h, int gravity) {
        return placed(Overlays.passive(c, w, h, FLAGS), gravity);
    }

    /** A full-screen panel window (keystone, lens, eye guard screens). */
    public static WindowManager.LayoutParams fullscreenParams() {
        return params(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.TOP | Gravity.START);
    }

    /** A full-screen window that never takes keys or touches (AK overlay, key-less layers). */
    public static WindowManager.LayoutParams fullscreenPassive(Context c) {
        return passive(c, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.TOP | Gravity.START);
    }

    private static WindowManager.LayoutParams placed(WindowManager.LayoutParams lp, int gravity) {
        lp.gravity = gravity;
        lp.windowAnimations = 0;                      // we animate the content ourselves
        lp.setFitInsetsTypes(0);
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        return lp;
    }

    // ================================================================== panels
    /** The panel currently shown, or null. */
    public Panel current() { return current; }

    /**
     * Width in px taken at the right screen edge by the current panel window (its width plus its x
     * offset), or 0 when no panel is shown or it is not right-aligned. Main thread.
     */
    public int rightPanelWidth() {
        Panel p = current;
        if (p == null || !p.showing || p.root == null || p == aside) return 0;
        ViewGroup.LayoutParams vlp = p.root.getLayoutParams();
        if (!(vlp instanceof WindowManager.LayoutParams)) return 0;
        WindowManager.LayoutParams lp = (WindowManager.LayoutParams) vlp;
        int g = Gravity.getAbsoluteGravity(lp.gravity, View.LAYOUT_DIRECTION_LTR) & Gravity.HORIZONTAL_GRAVITY_MASK;
        if (g != Gravity.RIGHT) return 0;
        int w = p.root.getWidth() > 0 ? p.root.getWidth() : lp.width;
        return w > 0 ? w + Math.max(0, lp.x) : 0;
    }

    /**
     * Shows {@code p}, replacing the current panel (one panel at a time). If {@code p} is already
     * showing it stays and its timer is reset. Returns false if the window could not be added.
     * Main thread.
     */
    public boolean show(Panel p) {
        if (!onMain("show")) { main.post(() -> show(p)); return true; }
        if (p == current && p.showing) { resetAutoHide(p); return true; }
        if (current != null) dismiss(current, false);
        try {
            View content = p.onCreateView(app);
            PanelRoot root = new PanelRoot(app, p);
            root.addView(content, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
            WindowManager.LayoutParams lp = p.onCreateLayoutParams(app);
            lp.setTitle("Lumen" + p.getClass().getSimpleName());
            p.host = this;
            p.root = root;
            p.showSerial++;
            p.showing = true;
            current = p;
            frontChanged();                           // the overlays of Core go before the panel is drawn
            wm.addView(root, lp);
            // a panel with the keys counts as in front before its window has the focus (no overlay takes them meanwhile)
            if ((lp.flags & WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) == 0) KeyHook.front(p, true);
            Notify.relayout(app, true);               // card left of the new panel and above it
            root.post(() -> {
                if (p.showing) {
                    try { p.onShown(root); } catch (Throwable t) { Log.w(TAG, "onShown: " + t); }
                    Notify.relayout(app, false);      // the measured width (WRAP_CONTENT panels)
                }
            });
            resetAutoHide(p);
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "cannot show " + p.getClass().getSimpleName(), t);
            p.showing = false;
            if (current == p) current = null;
            return false;
        }
    }

    /** Shows {@code p} or, if it is the current panel, dismisses it (gear / source key toggles). */
    public void toggle(Panel p) {
        if (p.showing && p == current) dismiss(p, true); else show(p);
    }

    /** Dismisses every panel (not static windows). Main thread. */
    public void dismissAll(boolean animate) {
        if (!onMain("dismissAll")) { main.post(() -> dismissAll(animate)); return; }
        if (current != null) dismiss(current, animate);
    }

    void dismiss(Panel p, boolean animate) {
        if (!onMain("dismiss")) { main.post(() -> dismiss(p, animate)); return; }
        if (!p.showing) return;
        p.showing = false;
        KeyHook.front(p, false);
        if (aside == p) aside = null;
        if (current == p) {
            current = null;
            main.removeCallbacks(autoHide);
            frontChanged();
        }
        final View root = p.root;
        final int serial = p.showSerial;
        Runnable remove = () -> {
            try {
                if (root != null && root.isAttachedToWindow()) wm.removeViewImmediate(root);
            } catch (Throwable t) {
                Log.w(TAG, "remove: " + t);
            }
            Notify.relayout(app, false);                  // card back to the screen edge
            // The same panel object may have been shown again while this exit animation ran (e.g.
            // Source pressed twice quickly): then the old show's onDismissed must not tear down the
            // new show's views and callbacks.
            if (p.showSerial != serial) {
                Log.i(TAG, p.getClass().getSimpleName() + " re-shown during its exit: old onDismissed skipped");
                return;
            }
            try { p.onDismissed(); } catch (Throwable t) { Log.w(TAG, "onDismissed: " + t); }
        };
        p.exitThen(root, animate, main, remove);
    }

    void resetAutoHide(Panel p) {
        if (p != current || p == aside) return;
        main.removeCallbacks(autoHide);
        long ms = p.stay().ms;
        if (ms > 0) main.postDelayed(autoHide, ms);
    }

    // ================================================================== tool screens (org.lumen.menu.KeyTools)
    /**
     * {@code on}: a tool screen came in front (manual focus). The panel on screen steps aside: not focusable and not
     * drawn, its timer waiting. WindowManager gives the key focus to the topmost focusable window and this overlay
     * window sits above every activity, so without this the tool's window below never had the keys (LEFT moved the
     * menu). false: the same panel is back, on the same page and row, with the keys and a fresh timer.
     */
    @Override
    public void aside(boolean on) {
        if (!onMain("aside")) { main.post(() -> aside(on)); return; }
        Panel p = on ? current : aside;
        if (p == null || !p.showing || p.root == null || (on && aside != null)) return;
        aside = on ? p : null;
        try {
            ViewGroup.LayoutParams vlp = p.root.getLayoutParams();
            if (vlp instanceof WindowManager.LayoutParams) {
                WindowManager.LayoutParams lp = (WindowManager.LayoutParams) vlp;
                if (on) asideFlags = lp.flags;
                lp.flags = on ? lp.flags | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE : asideFlags;
                p.root.setVisibility(on ? View.INVISIBLE : View.VISIBLE);
                wm.updateViewLayout(p.root, lp);
            }
        } catch (Throwable t) {
            Log.w(TAG, "aside: " + t);
        }
        KeyHook.front(p, !on && (asideFlags & WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) == 0);
        Log.i(TAG, p.getClass().getSimpleName() + (on ? " aside for a tool screen" : " back after the tool screen"));
        if (on) {
            main.removeCallbacks(autoHide);
        } else {
            resetAutoHide(p);
            if (p.root instanceof PanelRoot) ((PanelRoot) p.root).graceAfterAside();
        }
        Notify.relayout(app, false);
    }

    /** A panel is on screen with the keys (not aside for a tool screen). */
    @Override
    public boolean panelOnScreen() {
        Panel p = current;
        return p != null && p.showing && p != aside;
    }

    /** The remote's menu key: the tool panel on screen takes it (Panel.takesMenuKey). */
    @Override
    public boolean menuKey(boolean held) {
        Panel p = current;
        return p != null && p != aside && p.menuKey(held);
    }

    /** Screen went off: close panels and the tool window at once (App's SCREEN_OFF hook). */
    public void onScreenOff() {
        dismissAll(false);
        closeTool();
    }

    // ================================================================== the tool window (ToolWindow)
    /**
     * Adds the window of {@code t} (ToolWindow.show): full screen, focusable, above every activity and above the panel
     * on screen, which steps aside for it (KeyTools). One tool window at a time: another one open closes first. False
     * when the window manager refused it. Main thread.
     */
    boolean addTool(ToolWindow t, View root, WindowManager.LayoutParams lp) {
        if (!onMain("addTool")) return false;
        if (tool != null && tool != t) tool.close();
        try {
            lp.setTitle("Lumen" + t.getClass().getSimpleName());
            tool = t;
            frontChanged();
            wm.addView(root, lp);
            return true;
        } catch (Throwable e) {
            Log.e(TAG, "cannot show " + t.getClass().getSimpleName(), e);
            tool = tool == t ? null : tool;           // the refused window is no tool on screen
            frontChanged();
            return false;
        }
    }

    /**
     * Removes the window of {@code t} (ToolWindow.close) on the next turn of the main loop: a tool closes inside its own
     * window's key dispatch, which ends before the window goes (a key that arrives meanwhile finds it closed). Main
     * thread.
     */
    void removeTool(ToolWindow t, View root) {
        boolean front = tool == t;
        if (tool == t) tool = null;
        if (front) frontChanged();
        main.post(() -> {
            try {
                if (root.getParent() != null || root.isAttachedToWindow()) wm.removeViewImmediate(root);
            } catch (IllegalArgumentException notAdded) {
                // not added: nothing to remove
            } catch (Throwable e) {
                Log.w(TAG, "removeTool: " + e);
            }
        });
    }

    /** The tool window on screen, null when none. */
    public ToolWindow tool() { return tool; }

    // ================================================================== what is in front (CoreOverlay)
    /**
     * A panel (also one aside for a tool screen) or a tool screen is in front of the picture: Core's overlays (the
     * modules' cards, the picture HUD) are not drawn meanwhile, so no menu screenshot ever shows them. Main thread.
     */
    public boolean covered() {
        return current != null || tool != null;
    }

    /** {@code r} runs on the main thread whenever {@link #covered} or a notice card may have changed. */
    public void watchFront(Runnable r) {
        fronts.add(r);
    }

    /** A panel, a tool screen or a notice card came or went (Notify calls it too). Main thread. */
    void frontChanged() {
        for (Runnable r : new ArrayList<>(fronts)) {
            try {
                r.run();
            } catch (Throwable e) {
                Log.w(TAG, "front: " + e);
            }
        }
    }

    private void closeTool() {
        ToolWindow t = tool;
        if (t == null) return;
        Log.i(TAG, "closing " + t.getClass().getSimpleName());
        t.close();
    }

    // ================================================================== static windows
    /** Adds a module-owned window (not a Panel). Returns false on failure. Main thread. */
    public boolean addStatic(View v, WindowManager.LayoutParams lp) {
        if (!onMain("addStatic")) return false;
        try {
            if (lp.getTitle() == null || lp.getTitle().length() == 0) lp.setTitle("LumenOverlay");
            if (v.getParent() != null) {                     // still held by the window manager: take it back first
                Log.w(TAG, "addStatic: " + lp.getTitle() + " was still added, removing it first");
                try { wm.removeViewImmediate(v); } catch (Throwable ignored) {
                    // the window manager has let it go meanwhile; if not, the add below says so
                }
            }
            wm.addView(v, lp);
            statics.add(v);
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "addStatic", t);
            return false;
        }
    }

    public void updateStatic(View v, WindowManager.LayoutParams lp) {
        if (!onMain("updateStatic")) return;
        try {
            if (v.isAttachedToWindow()) wm.updateViewLayout(v, lp);
        } catch (Throwable t) {
            Log.w(TAG, "updateStatic: " + t);
        }
    }

    public void removeStatic(View v) {
        if (!onMain("removeStatic")) { main.post(() -> removeStatic(v)); return; }
        statics.remove(v);
        try {
            // Not gated on isAttachedToWindow(): a view added but not yet traversed (a re-add over a new
            // panel) reports false while the window manager still holds it, and that left the card's window
            // on screen for good ("Sleep timer off" stuck in the corner).
            if (v.getParent() != null || v.isAttachedToWindow()) wm.removeViewImmediate(v);
        } catch (IllegalArgumentException notAdded) {
            // not added: nothing to remove
        } catch (Throwable t) {
            Log.w(TAG, "removeStatic: " + t);
        }
    }

    private static boolean onMain(String what) {
        if (Looper.myLooper() == Looper.getMainLooper()) return true;
        Log.w(TAG, what + " called off the main thread");
        return false;
    }

    // ================================================================== root view of a panel
    /** Wraps every panel: key routing, timer reset, BACK, media keys, focus loss. */
    private final class PanelRoot extends FrameLayout {
        private final Panel panel;
        private final PanelKeys keys;
        private boolean hadFocus;
        private final Runnable focusLostCheck = new Runnable() {
            @Override public void run() {
                if (panel.showing && panel != aside && !hasWindowFocus()) {
                    Log.i(TAG, "focus lost: closing " + panel.getClass().getSimpleName());
                    dismiss(panel, true);
                }
            }
        };

        PanelRoot(Context c, Panel panel) {
            super(c);
            this.panel = panel;
            keys = new PanelKeys(TAG, app, panel, new PanelKeys.Root() {
                @Override public void resetAutoHide(Panel p) { OverlayHost.this.resetAutoHide(p); }

                @Override public void dismiss(Panel p) { OverlayHost.this.dismiss(p, true); }

                @Override public boolean viewsDispatch(KeyEvent ev) { return PanelRoot.super.dispatchKeyEvent(ev); }

                @Override public View focused() { return PanelRoot.this.findFocus(); }
            });
            setClipChildren(false);
        }

        @Override
        public boolean dispatchKeyEvent(KeyEvent ev) {
            return keys.dispatch(ev);
        }

        @Override
        public void onWindowFocusChanged(boolean hasFocus) {
            super.onWindowFocusChanged(hasFocus);
            KeyHook.windowFocus(this, hasFocus);              // the keys are this panel's, never a developer card's
            if (!hasFocus) keys.focusLost();
            panel.onFocus(hasFocus);
            if (hasFocus) {
                hadFocus = true;
                removeCallbacks(focusLostCheck);
            } else if (hadFocus) {
                // Another window took focus (assistant, an activity we launched): close, after a
                // short grace period that ignores transient focus changes.
                removeCallbacks(focusLostCheck);
                postDelayed(focusLostCheck, 300);
            }
        }

        /** Back from aside: the window focus comes back by itself; when another window keeps it, the panel closes. */
        void graceAfterAside() {
            removeCallbacks(focusLostCheck);
            postDelayed(focusLostCheck, BACK_FOCUS_MS);
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (hasWindowFocus()) KeyHook.windowFocus(this, true);
        }

        @Override
        protected void onDetachedFromWindow() {
            removeCallbacks(focusLostCheck);
            KeyHook.windowFocus(this, false);
            panel.onFocus(false);
            super.onDetachedFromWindow();
        }
    }

}
