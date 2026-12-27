// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.text.InputType;
import android.provider.Settings;
import android.util.Log;

import org.lumen.menu.CustomMode;
import org.lumen.menu.CustomModes;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuProfile;
import org.lumen.menu.MenuState;
import org.lumen.menu.NameCheck;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.menu.ProjectorFeatures.Confirm;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.ResultKind;
import org.lumen.menu.ValueSource;
import org.lumen.projector.R;
import org.lumen.ui.TvFocus;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;
import java.util.function.Consumer;

/**
 * User picture modes, the stock flow of every model whose stock has them (newsettings PictureViewModel /
 * CustomizeDataManager): the names live in the stock Settings.System list, the vendor keeps each mode's values under
 * the id it gave the mode. The menu lists them after the stock modes with a "Custom" entry while fewer than ten exist;
 * that entry asks for a name, makes the mode from the one in use and opens its picture settings. "Based on" and
 * "Delete" show only while a user mode is in use. The device adapter sends the vendor calls.
 */
public final class CustomPictures implements ValueSource {
    private static final String TAG = "LumenCustomPicture";

    private static final Set<FeatureId> ROWS = Collections.unmodifiableSet(EnumSet.of(FeatureId.PICTURE_CUSTOM_NEW,
            FeatureId.PICTURE_CUSTOM_DELETE));

    private final Context app;
    private final ProjectorFeatures dev;
    private final MenuProfile profile;

    CustomPictures(Context app, ProjectorFeatures dev, MenuProfile profile) {
        this.app = app;
        this.dev = dev;
        this.profile = profile;
    }

    @Override public Set<FeatureId> features() { return ROWS; }

    @Override public boolean available(FeatureId f) { return dev.implemented().contains(f) && dev.available(f); }

    /** The id the vendor gave the last new mode: its name goes into the stock list only after the adapter has answered. */
    private static volatile Integer made;

    /** The adapter: the vendor made the mode {@code id} just now. */
    public static void made(int id) { made = id; }

    /** The vendor ids that are user modes: those of the stock list and the one made just now. Any thread. */
    public static Set<Integer> ids(Context c) {
        Set<Integer> ids = loaded(c).ids();
        Integer m = made;
        if (m != null) ids.add(m);
        return ids;
    }

    /** The modes of the user, null when Android does not say them now: no list may be written then, it would take the names of the others away. */
    static CustomModes load(Context c) {
        try {
            return CustomModes.parse(Settings.System.getString(c.getContentResolver(), CustomModes.SETTING));
        } catch (RuntimeException e) {
            Log.w(TAG, "read " + e);
            return null;
        }
    }

    /** The same for whoever only shows them: a list that is not known names none. */
    static CustomModes loaded(Context c) {
        CustomModes m = load(c);
        return m == null ? CustomModes.NONE : m;
    }

    /** Writes the list and reads it back; false when the setting did not take it. */
    static boolean save(Context c, CustomModes m) {
        try {
            Settings.System.putString(c.getContentResolver(), CustomModes.SETTING, m.json());
            return m.equals(load(c));
        } catch (RuntimeException e) {
            Log.w(TAG, "write " + e);
            return false;
        }
    }

    /**
     * The user modes as picture.mode options after the stock ones (their names as labels), and the user mode rows shown
     * only while one of them is in use (stock isCustomizeImageMode).
     */
    @Override public void read(MenuState now, MenuState.Builder b) {
        if (profile.has(FeatureId.PICTURE_CUSTOM_NEW)) b.add(loaded(app).rows(profile.options(FeatureId.PICTURE_MODE), now));
    }

    /** Who waits for the name typed on the shared edit screen (one at a time, the screen is modal). */
    private static Consumer<String> naming;
    /** The user modes when the name was asked (the names a new one may not take). */
    private static CustomModes namingList = CustomModes.NONE;

    /**
     * The name field of the shared edit screen (TextFields.PICTURE_MODE_NAME): the stock PopWindowDialog type 254 title
     * picture_name_state_text, its ChinaInputFilter(24) with the input_max_tip_msg toast, the stock checks on OK.
     */
    static TextField nameField() {
        return new TextField() {
            @Override public int title() { return R.string.lumen_m_custom_name; }
            @Override public int hint() { return 0; }
            @Override public int inputType() { return InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS; }
            @Override public String value(Context c) { return ""; }
            @Override public int problem(String text) {
                NameCheck n = namingList.check(text);
                if (n == NameCheck.EMPTY) return R.string.lumen_m_custom_name_empty;
                if (!CustomModes.fits(text)) return R.string.lumen_m_custom_name_max;
                return n == NameCheck.TAKEN ? R.string.lumen_m_custom_name_taken : 0;
            }
            @Override public boolean save(Context c, String text) {
                Consumer<String> to = naming;
                naming = null;
                if (to == null) return false;
                new Handler(Looper.getMainLooper()).post(() -> to.accept(text));
                return true;
            }
            @Override public int saved() { return 0; }
            @Override public int failed() { return R.string.lumen_m_toast_failed; }
            @Override public InputFilter[] filters(Context c) {
                return new InputFilter[] {(src, start, end, dest, ds, de) -> {
                    String next = dest.subSequence(0, ds) + src.subSequence(start, end).toString() + dest.subSequence(de, dest.length());
                    if (CustomModes.fits(next)) return null;
                    TvFocus.toast(c, R.string.lumen_m_custom_name_max, false);
                    return "";
                }};
            }
        };
    }

    /** The mode list's "Custom" entry: asks for the name of a new mode; {@code then} gets it. */
    static void askName(Context app, Consumer<String> then) {
        CustomModes there = load(app);
        if (there == null) TvFocus.toast(app, R.string.lumen_m_toast_failed, false);
        if (there == null || there.full()) return;
        namingList = there;
        naming = then;
        if (!TextEditActivity.open(app, TextFields.PICTURE_MODE_NAME)) naming = null;
    }

    /** A new mode called {@code name}, made from the one in use. */
    @Override public void set(FeatureId f, String name, Consumer<Result> cb) {
        if (f != FeatureId.PICTURE_CUSTOM_NEW) { cb.accept(Result.failed(null)); return; }
        // no mode is made whose name has no place to go: the vendor keeps it, and no menu could delete it
        CustomModes there = load(app);
        if (!dev.ready() || there == null) { cb.accept(Result.notReady()); return; }
        dev.run(FeatureId.PICTURE_CUSTOM_NEW, r -> {
            Integer id = r == null || r.after == null ? null : CustomModes.value(r.after.get(FeatureId.PICTURE_MODE));
            // stock adds the name as soon as the vendor gave the id, before the mode is selected
            boolean named = id != null && save(app, there.plus(new CustomMode(name, id)));
            Log.i(TAG, "new mode " + name + " -> " + id + " " + (r == null ? null : r.kind) + (named ? "" : ", its name is not stored"));
            cb.accept(r == null || r.kind != ResultKind.DONE || !named ? Result.failed(r == null ? null : r.after) : r);
        });
    }

    @Override public Note blocked(FeatureId f, String value, MenuState now) {
        // a delete with no mode of the user in use: the rows only show what is there
        return f == FeatureId.PICTURE_CUSTOM_DELETE && inUse(now) == null ? Note.text(null, false) : null;
    }

    @Override public Confirm confirm(FeatureId f, String value, MenuState now) {
        return f == FeatureId.PICTURE_CUSTOM_DELETE ? new Confirm("lumen_m_custom_delete_ask", null, "lumen_m_custom_confirm") : null;
    }

    private CustomMode inUse(MenuState now) { return now == null ? null : loaded(app).of(now.get(FeatureId.PICTURE_MODE)); }

    /** "Delete" of the user mode in use: the vendor's delete, then the name. */
    @Override public void run(FeatureId f, Consumer<Result> cb) {
        if (f != FeatureId.PICTURE_CUSTOM_DELETE) { cb.accept(Result.failed(null)); return; }
        if (!dev.ready()) { cb.accept(Result.notReady()); return; }
        dev.read(st -> {
            CustomMode m = inUse(st);
            if (m == null) { cb.accept(Result.failed(st)); return; }
            dev.run(FeatureId.PICTURE_CUSTOM_DELETE, r -> {
                Log.i(TAG, "delete " + m + " " + (r == null ? null : r.kind));
                boolean gone = r != null && r.kind == ResultKind.DONE;
                if (gone) made = null;
                CustomModes there = load(app);
                cb.accept(gone && there != null && save(app, there.minus(m.value)) ? r : Result.failed(r == null ? null : r.after));
            });
        });
    }
}
