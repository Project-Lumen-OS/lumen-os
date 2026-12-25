// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ui;

import android.animation.ObjectAnimator;
import android.content.Context;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;

/**
 * One focusable overlay window managed by {@link OverlayHost} (quick panel, source chooser,
 * dialogs). At most one Panel is shown at a time; showing another one dismisses the current one.
 *
 * Lifecycle (all on the main thread):
 *   OverlayHost.show(panel) -> onCreateView(ctx) once per show -> window added -> onShown(root)
 *   -> keys: every key resets the auto-hide timer; onKeyEvent() sees it first; BACK (UP) calls
 *      onBack() and dismisses the panel when that returns false
 *   -> dismiss(): animateOut() then window removed -> onDismissed().
 * The panel also closes on: auto-hide timeout, ACTION_CLOSE_SYSTEM_DIALOGS (HOME, assistant,
 * recents), screen off, and losing window focus to another window.
 *
 * Rules: never do HAL I/O here (use org.lumen.projector.Hal), keep onCreateView cheap (build views in
 * code, no XML inflation in hot paths), no blocking work on the main thread.
 */
public abstract class Panel {
    /** Default auto-hide: stock SettingActionContract.SHOW_TIME = 60000 (stock analysis). */
    public static final long DEFAULT_AUTO_HIDE_MS = 60_000;

    OverlayHost host;
    View root;
    boolean showing;
    /** Incremented by OverlayHost on every show; a late exit of an older show checks it. */
    int showSerial;

    /** Builds the content. ctx is the application context (themed for framework widgets). */
    protected abstract View onCreateView(Context ctx);

    /** Window parameters. Default: right side, full height, 0.34 x W wide, focusable. */
    protected WindowManager.LayoutParams onCreateLayoutParams(Context ctx) {
        int w = Math.round(ctx.getResources().getDisplayMetrics().widthPixels * PanelTheme.PANEL_WIDTH_FRACTION);
        return OverlayHost.params(w, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END | Gravity.TOP);
    }

    /** Milliseconds without a key after which the panel closes; 0 = never. */
    protected long autoHideMs() { return DEFAULT_AUTO_HIDE_MS; }

    /** BACK pressed. Return true when consumed (e.g. went up one page); false closes the panel. */
    protected boolean onBack() { return false; }

    /** Every key event before the view hierarchy gets it. Return true to consume. */
    protected boolean onKeyEvent(KeyEvent ev) { return false; }

    /**
     * A tool panel (the fine corner adjustment, the zoom card): true = the remote's menu key, the gear, is this panel's
     * KEYCODE_MENU (a short press reaches {@link #onKeyEvent} as one MENU press, a held gear {@link #onMenuHeld})
     * instead of opening the quick menu over it (org.lumen.menu.KeyTools).
     */
    protected boolean takesMenuKey() { return false; }

    /** A tool panel's held gear (main thread, auto-hide timer restarted first): nothing unless the panel uses it. */
    protected void onMenuHeld() {}

    /** The window got or lost the keys, also when it goes: a motor that a held key moves has to stop, as no UP comes any more. */
    protected void onFocus(boolean has) {}

    /** Window added and laid out: start the enter animation. Default: slide in from the right. */
    protected void onShown(View root) {
        float dx = PanelTheme.pxf(root.getContext(), PanelTheme.PANEL_SLIDE);
        root.setTranslationX(dx);
        root.setAlpha(0f);
        root.animate().translationX(0f).setDuration(PanelTheme.PANEL_ENTER_MS)
                .setInterpolator(PanelTheme.panelInterpolator()).withLayer().start();
        ObjectAnimator fade = ObjectAnimator.ofFloat(root, View.ALPHA, 0f, 1f);
        fade.setDuration(PanelTheme.PANEL_FADE_MS);
        fade.start();
    }

    /** Exit animation; must call {@code end} exactly once. Default: slide out to the right. */
    protected void animateOut(View root, Runnable end) {
        float dx = PanelTheme.pxf(root.getContext(), PanelTheme.PANEL_SLIDE);
        root.animate().cancel();
        root.animate().translationX(dx).alpha(0f).setDuration(PanelTheme.PANEL_EXIT_MS)
                .setInterpolator(PanelTheme.panelInterpolator()).withLayer().withEndAction(end).start();
    }

    /** Window removed. Release listeners / pending HAL result callbacks here. */
    protected void onDismissed() {}

    /**
     * Both hosts' exit of this panel: the exit animation, then {@code remove} exactly once (also when the animation
     * throws, and after the exit time when it never ends); at once without the animation or a window.
     */
    final void exitThen(View root, boolean animate, Handler main, Runnable remove) {
        if (animate && root != null && root.isAttachedToWindow()) {
            final boolean[] done = {false};
            Runnable once = () -> { if (!done[0]) { done[0] = true; remove.run(); } };
            try {
                animateOut(root, once);
            } catch (Throwable t) {
                once.run();
                return;
            }
            main.postDelayed(once, PanelTheme.PANEL_EXIT_MS + 300);   // safety net
        } else {
            remove.run();
        }
    }

    // ------------------------------------------------------------------ final API
    public final boolean isShowing() { return showing; }

    /** Close this panel (animated). Safe to call twice. Main thread. */
    public final void dismiss() {
        if (host != null) host.dismiss(this, true);
    }

    /** Restart the auto-hide timer (e.g. after an async value change the user is watching). */
    public final void resetAutoHide() {
        if (host != null) host.resetAutoHide(this);
    }

    public final View rootView() { return root; }

    /**
     * The remote's menu key while this panel is on screen (the host's KeyTools.Host#menuKey): a tool panel takes it, a
     * short press arrives as one KEYCODE_MENU press through the panel's window (the host's key routing and auto-hide
     * timer), a held gear restarts the auto-hide timer and reaches {@link #onMenuHeld}. False when this is no tool
     * panel.
     */
    final boolean menuKey(boolean held) {
        if (!showing || root == null || !takesMenuKey()) return false;
        if (!held) {
            long t = SystemClock.uptimeMillis();
            root.dispatchKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MENU, 0));
            root.dispatchKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MENU, 0));
        } else {
            resetAutoHide();
            onMenuHeld();
        }
        return true;
    }

    /** Format helper: a translucent overlay window format. */
    static int format() { return PixelFormat.TRANSLUCENT; }
}
