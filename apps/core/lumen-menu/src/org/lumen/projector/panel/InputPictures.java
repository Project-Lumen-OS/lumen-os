// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

import org.lumen.menu.FeatureId;
import org.lumen.menu.HdrFormat;
import org.lumen.menu.InputCopy;
import org.lumen.menu.MenuProfile;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.projector.R;

/**
 * The page "Picture on every input" of the picture settings (rule 2.0: an option, off = stock): Same settings
 * on all inputs, Copy to all inputs, Undo copy and, where the profile has it, Copy into Game, over {@link InputCopy}
 * (plain Java, the device adapter's own
 * setters). The copies live in the app's preferences; nothing stored and the switch off = stock, nothing is read.
 * The menu asks before each copy and before an undo; the vendor's input, signal and picture mode events let the input
 * on screen take what it still has to take ({@link #check}, ProjectorMenu.onTvEvent).
 */
final class InputPictures {
    private static final String TAG = "LumenInputs";
    static final String PREFS = "lumen_input_pictures";
    static final String KEY = "copies";
    private static final String ON = "on", OFF = "off";

    /** The rows of the page, all the menu's own (MenuSpec.MODULE_SCREENS and MODULE_SETTINGS). */
    static final Set<FeatureId> ROWS = Collections.unmodifiableSet(EnumSet.of(FeatureId.PICTURE_INPUTS_SAME,
            FeatureId.PICTURE_INPUTS_COPY, FeatureId.PICTURE_INPUTS_UNDO, FeatureId.PICTURE_INPUTS_GAME));

    interface Host {
        void confirm(CharSequence title, CharSequence msg, CharSequence ok, Runnable onOk);
        void toast(int res);
        /** A stock note (the picture page closed in an AI or Performance mode) for the row {@code f}. */
        void note(ProjectorFeatures.Note n, FeatureId f);
        void refresh();
        MenuState state();
        /** The label of a picture mode token as the mode list shows it. */
        CharSequence modeLabel(String token);
        CharSequence formatLabel(HdrFormat f);
        CharSequence text(int res, Object... args);
    }

    private final Host host;
    private final InputCopy copy;

    InputPictures(Context app, ProjectorFeatures dev, MenuProfile profile, Host host) {
        this.host = host;
        this.copy = new InputCopy(dev, profile, store(app));
    }

    /** The model's profile has the page (base.menu.json: every model). */
    static boolean on(MenuProfile p) { return p.has(FeatureId.PICTURE_INPUTS_COPY); }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    static InputCopy.Store store(Context c) {
        return new InputCopy.Store() {
            @Override public String load() {
                try {
                    return prefs(c).getString(KEY, "");
                } catch (RuntimeException e) {
                    Log.w(TAG, "read " + e);
                    return "";
                }
            }

            @Override public void save(String text) {
                if (text == null || text.isEmpty()) prefs(c).edit().remove(KEY).apply();
                else prefs(c).edit().putString(KEY, text).apply();
            }
        };
    }

    /** A copy or the switch is stored (cheap, no device): only then do the vendor events lead to a read. */
    static boolean stored(Context c) {
        try {
            String t = prefs(c).getString(KEY, "");
            return t != null && !t.isEmpty();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** {@code st} with the switch's value and Undo copy shown only while the mode and signal type on screen have one. */
    MenuState merge(MenuState st) {
        if (st == null) return null;
        MenuState.Builder b = MenuState.builder();
        b.put(FeatureId.PICTURE_INPUTS_SAME, copy.same() ? ON : OFF);
        if (!copy.canUndo(st)) b.hide(FeatureId.PICTURE_INPUTS_UNDO);
        if (!InputCopy.canGame(st)) b.hide(FeatureId.PICTURE_INPUTS_GAME);   // the game picture on screen
        return st.with(b.build());
    }

    /** A press on Copy to all inputs, Undo copy or Copy into Game. */
    void action(FeatureId f) {
        CharSequence[] what = what();
        if (what == null) { host.toast(R.string.lumen_m_toast_not_ready); host.refresh(); return; }
        if (f == FeatureId.PICTURE_INPUTS_COPY) {
            host.confirm(host.text(R.string.lumen_m_inputs_copy), host.text(R.string.lumen_m_inputs_copy_ask, what[0], what[1]),
                    host.text(R.string.lumen_m_inputs_copy), () -> copy.copy(d -> done(f, d, R.string.lumen_m_inputs_copied)));
        } else if (f == FeatureId.PICTURE_INPUTS_UNDO) {
            host.confirm(host.text(R.string.lumen_m_inputs_undo), host.text(R.string.lumen_m_inputs_undo_ask, what[0], what[1]),
                    host.text(R.string.lumen_m_inputs_undo), () -> copy.undo(d -> done(f, d, R.string.lumen_m_inputs_undone)));
        } else if (f == FeatureId.PICTURE_INPUTS_GAME) {
            host.confirm(host.text(R.string.lumen_m_inputs_game), host.text(R.string.lumen_m_inputs_game_ask, what[0], what[1]),
                    host.text(R.string.lumen_m_inputs_game),
                    () -> copy.copyToGame(d -> done(f, d, R.string.lumen_m_inputs_game_done)));
        }
    }

    /** The switch: on asks first (it copies at once), off is stock again at once. */
    void setSame(boolean on) {
        if (!on) { copy.setSame(false, d -> host.refresh()); return; }
        CharSequence[] what = what();
        if (what == null) { host.toast(R.string.lumen_m_toast_not_ready); host.refresh(); return; }
        // the question takes the page title: the switch title is too long for the question header in ru, de, pl
        host.confirm(host.text(R.string.lumen_m_inputs), host.text(R.string.lumen_m_inputs_same_ask, what[0], what[1]),
                host.text(R.string.lumen_turn_on),
                () -> copy.setSame(true, d -> done(FeatureId.PICTURE_INPUTS_SAME, d, R.string.lumen_m_inputs_copied)));
        host.refresh();                                       // the row shows off until the copy is done
    }

    /** A write the user made in the menu (its read-back): with the switch on, the change goes to every input. */
    void afterWrite(FeatureId f, MenuState after) {
        try {
            copy.afterWrite(f, after);
        } catch (RuntimeException e) {
            Log.w(TAG, "after write " + f + ": " + e);
        }
    }

    /** The input on screen takes its copies now (a vendor event, the menu opened, a picture mode changed). */
    void check() {
        try {
            copy.check(d -> {
                if (d.written > 0) Log.i(TAG, "input took " + d);
                if (d.written > 0) host.refresh();
            });
        } catch (RuntimeException e) {
            Log.w(TAG, "check: " + e);
        }
    }

    private void done(FeatureId f, InputCopy.Done d, int doneText) {
        Log.i(TAG, f.id + ": " + d);
        switch (d.outcome) {
            case DONE: host.toast(doneText); break;
            case LOCKED: host.note(d.note, f); break;
            case FAILED: host.toast(R.string.lumen_m_toast_failed); break;
            default: break;
        }
        host.refresh();
    }

    /** The picture mode and signal type on screen as the question names them, null while not read. */
    private CharSequence[] what() {
        MenuState st = host.state();
        if (InputCopy.key(st) == null) return null;
        return new CharSequence[]{host.modeLabel(st.get(FeatureId.PICTURE_MODE)), host.formatLabel(st.format())};
    }
}
