// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote.keys;

import android.content.Context;
import android.util.Log;
import android.util.SparseArray;
import android.view.KeyEvent;

import org.lumen.projector.R;
import org.lumen.ui.TvFocus;

/**
 * The one handler of the keys a user gave an app or a projector action (KeyTargets), for every projector app and model. Remote keys come from the
 * app's KeyReceiver (global keys), keyboard keys from KeyFilterService. A short press opens the app at the key's UP,
 * a held key asks which app it opens (stock: holding a custom key opens its edit dialog). A key without an app keeps
 * its normal action. An app that is gone loses the key, which works as before again. While the "Remote buttons"
 * screen is open the keys open nothing; while it waits for a key, it gets every key (power excepted). While the
 * updater finishes an install ({@link UpdateHold}, seconds) every global key is held here (power excepted).
 */
public final class KeyBind {
    /** The screen waiting for a key. */
    public interface Capture {
        void onKey(int code);
    }

    private static volatile Capture capture;
    private static volatile boolean screenOpen;
    private static final SparseArray<KeyPress> PRESSES = new SparseArray<>();

    private KeyBind() {}

    static void capture(Capture c) {
        capture = c;
    }

    static void screenOpen(boolean open) {
        screenOpen = open;
        if (!open) capture = null;
    }

    /**
     * A global key of the projector app (KeyReceiver, after its own guards: install, light off, power, eye mask,
     * auto keystone). ready = first setup is done. True = handled here, the receiver stops.
     */
    public static boolean onGlobalKey(Context c, KeyEvent e, boolean ready) {
        int code = e.getKeyCode();
        // the update's last step copies the vendor's config into the new system (UpdateHold): no input switch, panel or
        // picture key for those seconds; power still works
        if (UpdateHold.active() && code != KeyEvent.KEYCODE_STB_POWER && code != KeyEvent.KEYCODE_POWER) {
            if (firstDown(e)) Log.i(KeyBinds.TAG, "update finishing: key " + code + " held");
            return true;
        }
        Capture cap = capture;
        if (cap != null) {
            if (code == KeyEvent.KEYCODE_STB_POWER || code == KeyEvent.KEYCODE_POWER) return false;
            if (firstDown(e)) cap.onKey(code);
            return true;
        }
        if (!KeyRules.bindable(code) || !KeyRules.remote(code)) return false;
        if (screenOpen) return true;
        return press(c, e, ready, KeyRules.unbound(code));
    }

    /** A keyboard key seen by KeyFilterService before the app in front. True = consumed. */
    static boolean onFilterKey(Context c, KeyEvent e) {
        int code = e.getKeyCode();
        boolean keyboardKey = KeyRules.bindable(code) && !KeyRules.remote(code);
        Capture cap = capture;
        if (cap != null) {
            if (!keyboardKey) return false;
            if (firstDown(e)) cap.onKey(code);
            return true;
        }
        if (!keyboardKey || screenOpen) return false;
        return press(c, e, true, KeyUnbound.HOST);
    }

    private static boolean firstDown(KeyEvent e) {
        return e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0;
    }

    private static boolean press(Context c, KeyEvent e, boolean ready, KeyUnbound unbound) {
        int code = e.getKeyCode();
        boolean own = unbound != KeyUnbound.HOST;
        if (firstDown(e)) {
            String app = ready ? appOf(c, code) : null;
            PRESSES.put(code, new KeyPress(app));
            return app != null || own;
        }
        KeyPress p = PRESSES.get(code);
        if (p == null) return own;
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            if (e.getRepeatCount() == 1 && ready && KeyRules.remote(code)) {
                p.held = true;
                Log.i(KeyBinds.TAG, KeyRules.label(code) + " held: which app");
                KeyBindActivity.pick(c, code);
            }
            return p.app != null || p.held || own;
        }
        PRESSES.remove(code);
        if (p.held) return true;
        if (e.isCanceled()) return p.app != null || own;
        if (p.app != null) {
            if (KeyTargets.open(c, p.app)) return true;
            gone(c, code);
        }
        if (!own) return false;
        if (ready) unbound(c, code, unbound);
        return true;
    }

    /** The key's app, or null; an app that is gone loses the key here. */
    private static String appOf(Context c, int code) {
        KeyBinds binds = KeyBinds.of(c);
        String app = binds.app(code);
        if (KeyTargets.off(c, app)) return null;                       // its binding stays for when the module is on again
        if (app == null || KeyTargets.usable(c, app)) return app;
        gone(c, code);
        return null;
    }

    private static void gone(Context c, int code) {
        KeyBinds binds = KeyBinds.of(c);
        Log.w(KeyBinds.TAG, KeyRules.label(code) + ": " + binds.app(code) + " is gone, the key works as before");
        binds.set(code, null);
        KeyFilter.sync(c);
        try {
            TvFocus.toast(c, R.string.lumen_remote_keys_gone, true);
        } catch (Throwable t) {
            Log.w(KeyBinds.TAG, "notice: " + t);
        }
    }

    private static void unbound(Context c, int code, KeyUnbound unbound) {
        if (unbound == KeyUnbound.ALL_APPS) KeyApps.allApps(c);
        else if (unbound == KeyUnbound.PICK) KeyBindActivity.pick(c, code);
        else if (unbound == KeyUnbound.SIGNAL) KeyActions.run(c, KeyActions.PREFIX + KeyActions.SIGNAL);
    }
}
