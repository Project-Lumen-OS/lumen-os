// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import org.lumen.menu.FeatureId;
import org.lumen.menu.InputCopy;
import org.lumen.menu.MenuProfile;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.menu.ProjectorFeatures.Confirm;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ValueSource;

/**
 * The page "Picture on every input" of the picture settings (an option, off = stock): Same settings on all inputs, Copy to all
 * inputs, Undo copy and, where the profile has it, Copy into Game, over {@link InputCopy} (plain Java, the device adapter's own
 * setters). The copies live in the app's preferences; nothing stored and the switch off = stock, nothing is read. Each copy and
 * the undo have a question. Whoever writes a picture value, the switch shares it; the vendor's input, signal and picture mode
 * events let the input on screen take what it still has to take.
 */
final class InputPictures implements ValueSource {
    private static final String TAG = "LumenInputs";
    static final String PREFS = "lumen_input_pictures";
    static final String KEY = "copies";
    private static final String ON = "on", OFF = "off";

    static final Set<FeatureId> ROWS = Collections.unmodifiableSet(EnumSet.of(FeatureId.PICTURE_INPUTS_SAME,
            FeatureId.PICTURE_INPUTS_COPY, FeatureId.PICTURE_INPUTS_UNDO, FeatureId.PICTURE_INPUTS_GAME));

    private final ProjectorFeatures dev;
    private final InputCopy copy;
    private final ValueText text;
    /** The model's profile has the page (base.menu.json: every model). */
    private final boolean on;
    private Runnable reread = () -> { };

    InputPictures(Context app, ProjectorFeatures dev, MenuProfile profile) {
        this.dev = dev;
        this.copy = new InputCopy(dev, profile, store(app));
        this.text = new ValueText(app, profile);
        this.on = profile.has(FeatureId.PICTURE_INPUTS_COPY);
    }

    /** What reads the values again after an input took its copies by itself. */
    void reread(Runnable r) { reread = r; }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    /** One for the process: what is saved later lands later. */
    private static final ExecutorService DISK = Executors.newSingleThreadExecutor(r -> new Thread(r, "lumen-input-pictures"));

    static InputCopy.Store store(Context c) {
        return new InputCopy.Store() {
            @Override public String load() {
                try {
                    return prefs(c).getString(KEY, "");
                } catch (RuntimeException e) {
                    Log.w(TAG, "read " + e);
                    return null;
                }
            }

            @Override public void save(String text, Consumer<Boolean> kept) {
                DISK.execute(() -> {
                    boolean ok = write(c, text);
                    new Handler(Looper.getMainLooper()).post(() -> kept.accept(ok));
                });
            }
        };
    }

    private static boolean write(Context c, String text) {
        try {
            SharedPreferences.Editor e = prefs(c).edit();
            if (text.isEmpty()) e.remove(KEY);
            else e.putString(KEY, text);
            if (e.commit()) return true;
            Log.w(TAG, "the disk did not take the copies");
        } catch (RuntimeException e) {
            Log.w(TAG, "write " + e);
        }
        return false;
    }

    /** A copy or the switch is stored (cheap, no device): only then do the vendor events lead to a read. */
    static boolean stored(Context c) {
        String text = store(c).load();
        return text != null && !text.isEmpty();
    }

    @Override public Set<FeatureId> features() { return ROWS; }

    /** The switch, and Undo copy shown only while the mode and signal type on screen have one. */
    @Override public void read(MenuState now, MenuState.Builder b) {
        if (!on) return;
        b.put(FeatureId.PICTURE_INPUTS_SAME, copy.same() ? ON : OFF);
        b.hideIf(FeatureId.PICTURE_INPUTS_UNDO, !copy.canUndo(now));
        b.hideIf(FeatureId.PICTURE_INPUTS_GAME, !copy.canGame(now));   // the game picture on screen
    }

    /** Without a picture mode and a signal type there is nothing to name in the question and nothing to copy. */
    @Override public Note blocked(FeatureId f, String value, MenuState now) {
        return OFF.equals(value) || copy.key(now) != null ? null : Note.toast("lumen_m_toast_not_ready");
    }

    /** On asks first, it copies at once; off is stock again at once. */
    @Override public Confirm confirm(FeatureId f, String value, MenuState now) {
        if (OFF.equals(value)) return null;
        Object[] what = {text.now(FeatureId.PICTURE_MODE, now), text.format(now)};
        switch (f) {
            case PICTURE_INPUTS_COPY: return new Confirm("lumen_m_inputs_copy", "lumen_m_inputs_copy_ask", "lumen_m_inputs_copy", false, what);
            case PICTURE_INPUTS_UNDO: return new Confirm("lumen_m_inputs_undo", "lumen_m_inputs_undo_ask", "lumen_m_inputs_undo", false, what);
            case PICTURE_INPUTS_GAME: return new Confirm("lumen_m_inputs_game", "lumen_m_inputs_game_ask", "lumen_m_inputs_game", false, what);
            // the question takes the page title: the switch title is too long for the question header in ru, de, pl
            default: return new Confirm("lumen_m_inputs", "lumen_m_inputs_same_ask", "lumen_turn_on", false, what);
        }
    }

    @Override public void set(FeatureId f, String value, Consumer<Result> cb) {
        boolean same = ON.equals(value);
        copy.setSame(same, d -> cb.accept(result(f, d, same ? "lumen_m_inputs_copied" : null)));
    }

    @Override public void run(FeatureId f, Consumer<Result> cb) {
        if (f == FeatureId.PICTURE_INPUTS_COPY) copy.copy(d -> cb.accept(result(f, d, "lumen_m_inputs_copied")));
        else if (f == FeatureId.PICTURE_INPUTS_UNDO) copy.undo(d -> cb.accept(result(f, d, "lumen_m_inputs_undone")));
        else copy.copyToGame(d -> cb.accept(result(f, d, "lumen_m_inputs_game_done")));
    }

    private static Result result(FeatureId f, InputCopy.Done d, String done) {
        Log.i(TAG, f.id + ": " + d);
        switch (d.outcome) {
            case LOCKED: return Result.refusedWith(d.note, null);
            case FAILED: return Result.failed(null);
            case DONE: return Result.done(null, done == null ? null : Note.toast(done));
            default: return Result.done(null);
        }
    }

    /** With the switch on, a change goes to every input; a new picture mode takes this input's copies. */
    @Override public void wrote(FeatureId f, String value, MenuState after) {
        if (!on) return;
        if (f == FeatureId.PICTURE_MODE) moved();
        else if (after != null) share(f, after);
        else if (copy.same() && InputCopy.shares(f)) dev.read(st -> share(f, st));
    }

    private void share(FeatureId f, MenuState after) {
        try {
            copy.afterWrite(f, after);
        } catch (RuntimeException e) {
            Log.w(TAG, "after write " + f + ": " + e);
        }
    }

    /** The input on screen takes its copies now (nothing stored: no read). */
    @Override public void moved() {
        if (!on || !dev.ready()) return;
        try {
            copy.check(d -> {
                if (d.written == 0) return;
                Log.i(TAG, "input took " + d);
                reread.run();
            });
        } catch (RuntimeException e) {
            Log.w(TAG, "check: " + e);
        }
    }
}
