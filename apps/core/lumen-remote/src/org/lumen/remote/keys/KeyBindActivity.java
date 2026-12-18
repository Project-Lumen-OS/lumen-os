// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote.keys;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.view.KeyEvent;
import android.widget.Toast;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.util.List;

/**
 * "Remote buttons": the one screen of every model (settings, remote section). "Assign a button" waits for a key,
 * a key that may not change says so and the screen stays, any other opens the app list ("As before" first), and the
 * choice is saved on the projector (KeyBinds). Also opened on one key when the user holds it (KeyBind).
 */
public final class KeyBindActivity extends Activity implements KeyScreen.Env {
    static final String EXTRA_CODE = "org.lumen.remote.keys.CODE";
    /** A projector action the next key the user presses gets at once (KeyScreen's assign). */
    static final String EXTRA_ASSIGN = "org.lumen.remote.keys.ASSIGN";
    private static final long NOTE_MS = 2000;

    private KeyBinds binds;
    private KeyScreen screen;
    private KeyBindView view;
    private final Runnable clearNote = this::clearNote;

    /** The list of keys (settings row "Remote buttons"). */
    public static void open(Context c) {
        start(c, -1);
    }

    /**
     * The Lumen Store's "To a remote key" for a module's row (lumen-menu MenuRequest.PIN_KEYS): the screen waits for
     * the key at once, that key gets {@code action} (do:mod:PACKAGE/ID) and the list shows it saved.
     */
    public static void assign(Context c, String action) {
        startWith(c, new Intent(c, KeyBindActivity.class).putExtra(EXTRA_ASSIGN, action));
    }

    /** The app list of one key (the key was held, or an unbound custom key was pressed). */
    static void pick(Context c, int code) {
        start(c, code);
    }

    private static void start(Context c, int code) {
        startWith(c, new Intent(c, KeyBindActivity.class).putExtra(EXTRA_CODE, code));
    }

    private static void startWith(Context c, Intent i) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        try {
            c.startActivity(i);
        } catch (Throwable t) {
            Log.w(KeyBinds.TAG, "open the screen: " + t);
        }
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        binds = KeyBinds.of(this);
        show(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        show(intent);
    }

    private void show(Intent intent) {
        screen = new KeyScreen(this, intent == null ? -1 : intent.getIntExtra(EXTRA_CODE, -1),
                intent == null ? null : intent.getStringExtra(EXTRA_ASSIGN));
        view = new KeyBindView(this, screen, this);
        setContentView(view);
    }

    @Override
    protected void onResume() {
        super.onResume();
        KeyBind.screenOpen(true);
        if (screen.mode() == KeyScreenMode.CAPTURE) capture(true);
    }

    @Override
    protected void onPause() {
        KeyBind.screenOpen(false);
        KeyFilter.sync(this);
        super.onPause();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        boolean volume = code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN
                || code == KeyEvent.KEYCODE_VOLUME_MUTE;
        if (screen.mode() == KeyScreenMode.CAPTURE) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) screen.onCaptured(code);
            redraw();
            return !volume || super.dispatchKeyEvent(e);    // volume always works, it only shows the note
        }
        if (e.getAction() == KeyEvent.ACTION_DOWN && screen.onKey(code)) {
            redraw();
            return true;
        }
        return e.getAction() == KeyEvent.ACTION_UP && used(code) || super.dispatchKeyEvent(e);
    }

    /** The screen for dumpsys: the emulator key walk (apps/core/lumen-menu/test/ui/keys_walk.py) reads this line. */
    @Override
    public void dump(String prefix, FileDescriptor fd, PrintWriter w, String[] args) {
        super.dump(prefix, fd, w, args);
        KeyScreen s = screen;
        if (s == null) return;
        StringBuilder bound = new StringBuilder();
        for (int c : binds.bound()) bound.append(bound.length() == 0 ? "" : ",").append(c);
        w.println("keys.screen mode=" + s.mode() + " target=" + s.target() + " focus=" + s.focus() + " note=" + s.note()
                + " bound=" + bound);
    }

    private static boolean used(int code) {
        return code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN || code == KeyEvent.KEYCODE_DPAD_CENTER
                || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER || code == KeyEvent.KEYCODE_BACK
                || code == KeyEvent.KEYCODE_ESCAPE;
    }

    private void redraw() {
        view.invalidate();
        if (screen.note() == KeyNote.SAVED) {
            view.removeCallbacks(clearNote);
            view.postDelayed(clearNote, NOTE_MS);
        }
    }

    private void clearNote() {
        screen.clearNote();
        view.invalidate();
    }

    // ---- KeyScreen.Env

    @Override
    public String appOf(int code) {
        return binds.app(code);
    }

    @Override
    public void bind(int code, String pkg) {
        binds.set(code, pkg);
        KeyFilter.set(this, binds.anyKeyboard());
    }

    @Override
    public void clearAll() {
        binds.clearAll();
        KeyFilter.set(this, false);
    }

    @Override
    public int[] bound() {
        return binds.bound();
    }

    @Override
    public List<KeyApp> apps() {
        return KeyApps.launchable(this);
    }

    @Override
    public List<KeyApp> actions() {
        return KeyActions.available(this);
    }

    @Override
    public String keyName(int code) {
        return KeyNames.key(this, code);
    }

    @Override
    public String appName(String pkg) {
        return KeyTargets.label(this, pkg);
    }

    @Override
    public String text(KeyText t) {
        return KeyNames.text(this, t);
    }

    @Override
    public void capture(boolean on) {
        KeyBind.capture(on ? code -> runOnUiThread(() -> {
            screen.onCaptured(code);
            redraw();
        }) : null);
        KeyFilter.set(this, on || binds.anyKeyboard());
    }

    @Override
    public void close() {
        if (screen.note() == KeyNote.SAVED) {
            Toast.makeText(getApplicationContext(), KeyNames.text(this, KeyText.SAVED), Toast.LENGTH_SHORT).show();
        }
        finish();
    }
}
