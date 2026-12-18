// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote.keys;

import android.view.KeyEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * "Remote buttons" without Android views: the list of keys that have an app, waiting for a key, the choice of one
 * key ("As before", the projector actions, the apps). KeyBindActivity feeds it the keys and draws it (KeyBindView); host tests drive it directly.
 */
final class KeyScreen {
    /** What the screen needs from the projector app. */
    interface Env {
        String appOf(int code);

        void bind(int code, String pkg);

        void clearAll();

        int[] bound();

        List<KeyApp> apps();

        /** The projector actions of this model (KeyActions.available). */
        List<KeyApp> actions();

        String keyName(int code);

        String appName(String pkg);

        String text(KeyText t);

        void capture(boolean on);

        void close();
    }

    private final Env env;
    /** opened by holding a key or by an unbound custom key: closes after the choice */
    private final boolean fromKey;
    private KeyScreenMode mode = KeyScreenMode.LIST;
    private KeyNote note = KeyNote.NONE;
    private int focus;
    private int target = -1;
    private List<KeyApp> apps = Collections.emptyList();
    private List<KeyRow> rows;
    /** The action the next captured key gets at once (the Lumen Store's "To a remote key"), null for the app list. */
    private String preset;

    KeyScreen(Env env, int pickCode) {
        this(env, pickCode, null);
    }

    /**
     * {@code assign}: a projector action of this model (a Store module's row, do:mod:PACKAGE/ID) that the next key the
     * user presses runs, the screen waiting for it at once (the Store's "To a remote key", lumen-menu
     * MenuRequest.PIN_KEYS); an action this model does not offer is ignored and the list shows.
     */
    KeyScreen(Env env, int pickCode, String assign) {
        this.env = env;
        this.fromKey = KeyRules.bindable(pickCode);
        if (fromKey) {
            pick(pickCode);
            return;
        }
        rows = listRows();
        if (assign == null) return;
        for (KeyApp offered : env.actions()) {
            if (!offered.pkg.equals(assign)) continue;
            preset = assign;
            mode = KeyScreenMode.CAPTURE;                       // KeyBindActivity.onResume starts the capture
            return;
        }
    }

    KeyScreenMode mode() {
        return mode;
    }

    KeyNote note() {
        return note;
    }

    int focus() {
        return focus;
    }

    int target() {
        return target;
    }

    List<KeyRow> rows() {
        return rows;
    }

    void clearNote() {
        note = KeyNote.NONE;
    }

    /** A key pressed on the list or the app list (first DOWN or a repeat). True = used. */
    boolean onKey(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP:
                focus = Math.max(0, focus - 1);
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                focus = Math.min(rows.size() - 1, focus + 1);
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                activate(rows.get(focus));
                return true;
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_ESCAPE:
                back();
                return true;
            default:
                return false;
        }
    }

    /**
     * Any key while waiting: Back leaves, a key the user may change opens its app list (or, waiting for the Store's
     * action, gets that action at once and the list shows it saved), any other says so.
     */
    void onCaptured(int code) {
        if (mode != KeyScreenMode.CAPTURE) return;
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) {
            env.capture(false);
            preset = null;
            showList(0);
        } else if (KeyRules.bindable(code) && preset != null) {
            env.capture(false);
            env.bind(code, preset);
            preset = null;
            note = KeyNote.SAVED;
            showList(code);
        } else if (KeyRules.bindable(code)) {
            env.capture(false);
            pick(code);
        } else {
            note = KeyNote.FIXED;
        }
    }

    private void activate(KeyRow r) {
        switch (r.kind) {
            case ASSIGN:
                mode = KeyScreenMode.CAPTURE;
                note = KeyNote.NONE;
                env.capture(true);
                break;
            case BINDING:
                pick(r.code);
                break;
            case RESET_ALL:
                env.clearAll();
                note = KeyNote.SAVED;
                showList(0);
                break;
            case AS_BEFORE:
            case ACTION:
            case APP:
                env.bind(target, r.pkg);
                note = KeyNote.SAVED;
                if (fromKey) env.close(); else showList(target);
                break;
            default:
        }
    }

    private void back() {
        if (mode == KeyScreenMode.PICK && !fromKey) showList(target);
        else env.close();
    }

    private void pick(int code) {
        target = code;
        mode = KeyScreenMode.PICK;
        note = KeyNote.NONE;
        apps = env.apps();
        String current = env.appOf(code);
        List<KeyRow> out = new ArrayList<>();
        out.add(new KeyRow(KeyRowKind.AS_BEFORE, env.text(KeyText.AS_BEFORE), null, null, code, current == null));
        focus = 0;
        for (KeyApp a : env.actions()) {
            boolean chosen = a.pkg.equals(current);
            if (chosen) focus = out.size();
            out.add(new KeyRow(KeyRowKind.ACTION, a.label, null, a.pkg, code, chosen));
        }
        for (KeyApp a : apps) {
            boolean chosen = a.pkg.equals(current);
            if (chosen) focus = out.size();
            out.add(new KeyRow(KeyRowKind.APP, a.label, null, a.pkg, code, chosen));
        }
        rows = out;
    }

    /** Back to the list, the focus on the row of that key (else the first row). */
    private void showList(int code) {
        mode = KeyScreenMode.LIST;
        rows = listRows();
        focus = 0;
        for (int i = 0; i < rows.size(); i++) if (rows.get(i).kind == KeyRowKind.BINDING && rows.get(i).code == code) focus = i;
    }

    private List<KeyRow> listRows() {
        List<KeyRow> out = new ArrayList<>();
        out.add(new KeyRow(KeyRowKind.ASSIGN, env.text(KeyText.ASSIGN), null, null, -1, false));
        int[] bound = env.bound();
        for (int code : bound) {
            String pkg = env.appOf(code);
            out.add(new KeyRow(KeyRowKind.BINDING, env.keyName(code), env.appName(pkg), pkg, code, false));
        }
        if (bound.length > 0) out.add(new KeyRow(KeyRowKind.RESET_ALL, env.text(KeyText.RESET_ALL), null, null, -1, false));
        return out;
    }
}
