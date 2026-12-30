// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Intent;
import android.util.Log;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuSpec;
import org.lumen.menu.Section;
import org.lumen.menu.quick.FullLayout;
import org.lumen.menu.quick.QuickStore;
import org.lumen.projector.R;
import org.lumen.projector.ui.NavRow;
import org.lumen.projector.ui.Page;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** All settings as the user has arranged it: the order and the hidden rows of each section page, how that is stored, and the way into its editor. */
final class AllSettingsOrder {
    private static final String TAG = MenuController.TAG;
    /** Lumen Home's Customize Home (its backup page holds the file of the quick menu, All settings and Home). */
    private static final String HOME_CUSTOMIZE = "org.lumen.home.action.CUSTOMIZE";

    private final MenuController menu;
    private final MenuPages pages;

    AllSettingsOrder(MenuController menu, MenuPages pages) {
        this.menu = menu;
        this.pages = pages;
        this.store = new SecureQuickStore(menu.app, FullLayout.KEY);
    }

    /** The rows of {@code section}'s page as the menu has them, before the order of the user; null: none was built. */
    FullPageRows rows(String section) { return stock.get(section); }

    void built(String section, FullPageRows rows) { stock.put(section, rows); }

    /** Every page is there: the editor's row, and the stored order. */
    void begin() {
        editRow = editRow();
        load(true);
    }

    /**
     * The stock rows of each section page, the layout shown and its stored text (FullLayout in Settings.Secure
     * lumen_full_menu, read again whenever All settings opens: Lumen Home's settings backup may have restored it), the
     * editor's row at the end of the General page and the editor.
     */
    private final Map<String, FullPageRows> stock = new HashMap<>();
    private final QuickStore store;
    private FullLayout full = FullLayout.EMPTY;
    private String stored;
    private NavRow editRow;
    private FullEditPages edit;

    /** The editor of All settings, null in a menu without a General page. */
    FullEditPages editor() { return edit; }

    /** Reads the stored layout of All settings and lays every section page out for it ({@code force}: also unchanged). */
    void load(boolean force) {
        String raw = store.load();
        if (!force && (raw == null ? stored == null : raw.equals(stored))) return;
        stored = raw;
        FullLayout l = FullLayout.parse(raw);
        full = l != null ? l : FullLayout.EMPTY;
        for (String sec : stock.keySet()) arrange(sec);
    }

    /** One section page in the user's order without his hidden rows; its tile popup and the game popup follow. */
    void arrange(String sec) {
        Page p = pages.page(sec);
        FullPageRows r = stock.get(sec);
        if (p == null || r == null) return;
        r.apply(p, sec, full, MenuSpec.GENERAL.equals(sec) ? editRow : null);
        if (MenuSpec.GAME.equals(sec)) pages.layGamePopup();
        pages.tilePopup(sec);
    }

    /** The editor's row at the end of the General page (null without one): not a feature row, so never hidden. */
    private NavRow editRow() {
        if (pages.page(MenuSpec.GENERAL) == null) return null;
        edit = new FullEditPages(menu.app, host);
        return new NavRow(menu.app, menu.s(R.string.lumen_fe_edit), () -> MenuController.safe("all settings editor", () -> menu.push(edit.top())));
    }

    private final FullEditPages.Host host = new FullEditPages.Host() {
        @Override public List<String> categories() {
            List<String> out = new ArrayList<>();
            for (String c : menu.spec.allSettings) if (stock.containsKey(c)) out.add(c);
            return out;
        }

        @Override public CharSequence category(String sec) { return menu.s(Section.of(sec).category()); }

        @Override public List<List<FeatureId>> groups(String sec) {
            FullPageRows r = stock.get(sec);
            return r == null ? Collections.emptyList() : r.groups();
        }

        @Override public CharSequence title(String sec, FeatureId f) {
            FullPageRows r = stock.get(sec);
            CharSequence t = r == null ? null : r.title(f);
            return t != null ? t : menu.s(menu.profile.title(f));
        }

        @Override public FullLayout layout() { return full; }

        @Override public void save(FullLayout l, String sec) {
            full = l;
            stored = l.isEmpty() ? null : l.write();
            if (!(stored == null ? store.clear() : store.save(stored))) Log.w(TAG, "all settings layout not stored");
            arrange(sec);
        }

        @Override public void push(Page p) { menu.push(p); }

        @Override public void refresh(int index) { menu.window.redraw(index); }

        @Override public void openBackup() {
            menu.closeThen(() -> {
                Intent i = new Intent(HOME_CUSTOMIZE).putExtra("page", "backup").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    menu.app.startActivity(i);
                } catch (RuntimeException e) {
                    Log.w(TAG, "home backup: " + e);
                    menu.host.toast(R.string.lumen_m_toast_failed);
                }
            });
        }
    };
}
