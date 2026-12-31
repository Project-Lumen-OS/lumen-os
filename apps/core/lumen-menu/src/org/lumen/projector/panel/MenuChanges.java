// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.lumen.menu.Answer;
import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureStore;
import org.lumen.menu.FeatureStore.Origin;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.menu.ResultKind;
import org.lumen.menu.RowForm;
import org.lumen.menu.Section;
import org.lumen.menu.Trait;
import org.lumen.projector.R;
import org.lumen.projector.ui.Page;

/**
 * What becomes of a change that the user makes in the menu, from any row, tile, list or key: the refusal or the question that stands before
 * it, the write, and what the user is told of it. The values are those of the {@link FeatureStore}, and the rows show them.
 */
final class MenuChanges {
    private static final String TAG = MenuController.TAG;
    /** The eye protection mode used last (a model with modes): the tile's OK turns it back on. */
    private static final String KEY_EYE_ON = "eye_on";

    private final MenuController menu;
    private final FeatureStore store;
    private final SharedPreferences prefs;

    MenuChanges(MenuController menu) {
        this.menu = menu;
        this.store = menu.store;
        this.prefs = menu.app.getSharedPreferences(MenuController.PREFS, Context.MODE_PRIVATE);
    }

    /** The user's change of a value, from any row, tile or list. */
    void change(FeatureId f, String value) {
        send(f, store.check(f, value, Origin.MENU), () -> store.set(f, value, Origin.MENU, this::answered));
    }

    void action(FeatureId f) {
        if (FeatureId.PICTURE_CUSTOM_NEW == f) newPictureMode();
        else send(f, store.check(f, null, Origin.MENU), () -> store.run(f, Origin.MENU, this::answered));
    }

    /** {@code go} now, or when the menu is gone for a feature that acts without it; {@code no}: what stands in between. */
    private void send(FeatureId f, Answer no, Runnable go) {
        menu.asks();
        if (no != null) {
            answered(no);
            if (!no.same && no.kind != ResultKind.ASK) menu.refresh(); // it may come from values that are old by now
        } else if (f.is(Trait.CLOSE_FIRST)) menu.closeThen(go);
        else go.run();
    }

    /** What became of the user's change or action: the rows show the device's values already. */
    void answered(Answer a) {
        FeatureId f = a.feature;
        if (a.same) return;
        menu.outputWatch.after(f);                                    // eARC or output: the link comes up later
        if (!a.done()) {                                              // not taken: the row leaves the user's step at once
            menu.rows.forget(f);
            menu.showNow();
        }
        switch (a.kind) {
            case ASK: ask(a); return;                                 // on top of the values, which would take the focus
            case FAILED: menu.host.toast(R.string.lumen_m_toast_failed); break;
            case NOT_READY: menu.host.toast(R.string.lumen_m_toast_not_ready); break;
            default: note(a.note, f); break;
        }
        if (!a.done()) return;
        if (f == FeatureId.PICTURE_CUSTOM_DELETE) menu.window.pop();  // stock: BACK
        if (f == FeatureId.THEME) menu.window.theme();
        if (f == FeatureId.SETTINGS_MENU_SIDE || f == FeatureId.SETTINGS_MENU_DENSITY || f == FeatureId.SETTINGS_MENU_ARROWS) {   // open again at once in the new look
            menu.closeThen(() -> menu.window.openAll(MenuSpec.GENERAL, menu.rows.row(f)));
        }
    }

    /** The stock question inside the menu; Cancel leaves everything as it is. */
    private void ask(Answer question) {
        ProjectorFeatures.Confirm c = question.confirm;
        String msg = c.message == null ? null : c.args.length == 0 ? menu.named(c.message) : String.format(menu.locale(), menu.named(c.message), c.args);
        menu.window.ask(menu.named(c.title), msg, menu.named(c.ok), c.okFirst,
                () -> send(question.feature, null, () -> store.yes(question, this::answered)));
    }

    /** The "Custom" entry: a name first, then the mode is made from the one in use and its picture settings open. */
    private void newPictureMode() {
        CustomPictures.askName(menu.app, name -> MenuController.safe("new picture mode", () -> store.set(FeatureId.PICTURE_CUSTOM_NEW, name, Origin.MENU, a -> {
            answered(a);
            Page settings = menu.pages.sub(FeatureId.PICTURE_SETTINGS);
            if (!a.done() || !menu.window.showing()) return;
            if (settings != null) menu.pages.open(FeatureId.PICTURE_SETTINGS, settings);
            else menu.push(menu.pages.page(MenuSpec.PICTURE));
        })));
    }

    /** Eye protection: OK switches it, the mode used last comes back on a model with modes. */
    void toggleEye() {
        String to = MenuLayout.eyeToggle(menu.value(FeatureId.EYE), menu.profile.options(FeatureId.EYE),
                prefs.getString(KEY_EYE_ON, null), menu.profile.stockOption(FeatureId.EYE));
        if (to != null) change(FeatureId.EYE, to);
        else if (readyOrNote()) menu.refresh();               // not read yet: never a guessed value
    }

    /** The mode of now is the one that a switch gives back later. */
    void rememberEye(MenuState st) {
        String mode = st == null ? null : st.get(FeatureId.EYE);
        if (mode == null || RowForm.OFF.equals(mode) || mode.equals(prefs.getString(KEY_EYE_ON, null))) return;
        prefs.edit().putString(KEY_EYE_ON, mode).apply();
    }

    boolean readyOrNote() {
        if (menu.dev.ready()) return true;
        menu.host.toast(R.string.lumen_m_toast_not_ready);
        menu.refresh();
        return false;
    }

    /** True, and its stock note is shown, when {@code f} is closed now. */
    boolean refused(FeatureId f) {
        Note n = store.refusal(f, null);
        note(n, f);
        return n != null;
    }

    /** The stock refusal of a whole section page (the game page off HDMI, with Dolby Vision, in 3D), null for none. */
    Note refusal(String section) {
        return section == null || !menu.spec.hasSection(section) ? null : menu.dev.blockedPage(section, menu.now());
    }

    boolean refusedPage(String section) {
        Note n = refusal(section);
        notePage(n, section);
        return n != null;
    }

    void notePage(Note n, String section) { note(n, menu.s(Section.of(section).title)); }

    /** Shows a device note (R8: formatted, titled); {@code f} names the row for a row title. */
    void note(Note n, FeatureId f) { note(n, f == null ? null : menu.s(f.title)); }

    private void note(Note n, CharSequence row) {
        if (n == null || n.res == null && n.text == null) return;   // a silent refusal: the rows only re-read
        int id = n.res == null ? 0 : menu.app.getResources().getIdentifier(n.res, "string", menu.app.getPackageName());
        if (n.toast) {
            if (id != 0) menu.host.toast(id);
            return;
        }
        CharSequence text = n.text != null ? n.text : id == 0 ? null : words(id, n.args);
        CharSequence title = title(n.title, row);
        if (text == null) Log.w(TAG, "note without a text: " + n);
        else if (title == null || title.length() == 0) menu.host.note(text);
        else menu.host.note(title, text);
    }

    /** The text {@code id}; an argument "@name" is a text too. */
    private String words(int id, Object[] args) {
        if (args.length == 0) return menu.app.getString(id);
        Object[] said = args.clone();
        for (int i = 0; i < said.length; i++) if (said[i] instanceof String a && a.startsWith("@")) said[i] = menu.named(a.substring(1));
        return menu.app.getString(id, said);
    }

    /** The title of a note: that of its {@code row}, the text "@name", the words after "=", or none. */
    private CharSequence title(String said, CharSequence row) {
        if (said == null) return null;
        if (said.equals(Note.ROW_TITLE)) return row;
        return said.startsWith("@") ? menu.named(said.substring(1)) : said.startsWith("=") ? said.substring(1) : null;
    }
}
