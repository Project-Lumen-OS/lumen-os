// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import android.content.Context;
import android.text.format.DateFormat;
import android.text.format.Formatter;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import org.lumen.ui.Palette;

/**
 * Words, icons and colours of the showcase: a card's state line, a category's tab and icon, the menu page a module's
 * row goes to. One place, so the card, the passport and the page say the same.
 */
final class Looks {
    private Looks() {}

    /** The short state line of a card. */
    static String state(Context c, Card card) {
        switch (card.state) {
            case INSTALLED: return c.getString(R.string.store_card_installed);
            case BUILT_IN: return c.getString(R.string.store_card_built_in);
            case OFF: return c.getString(R.string.lumen_off);
            case UPDATE: return c.getString(R.string.store_card_update);
            case NEEDS_OS: return c.getString(R.string.store_card_needs_os);
            case NEEDS_CORE: return c.getString(R.string.store_card_needs_core);
            case RESTART: return c.getString(R.string.store_card_restart);
            case REFUSED: return c.getString(R.string.store_card_refused);
            case DOWNLOADING: return c.getString(R.string.store_state_downloading, card.percent);
            case INSTALLING: return c.getString(R.string.store_state_installing);
            case REMOVING: return c.getString(R.string.store_state_removing);
            case FAILED: return c.getString(R.string.store_card_failed);
            default: return c.getString(R.string.store_card_available);
        }
    }

    /** The longer state line of the passport (versions named). */
    static String stateLong(Context c, Card card) {
        switch (card.state) {
            case UPDATE: return c.getString(R.string.store_state_update, card.version);
            case NEEDS_OS: return c.getString(R.string.store_state_needs_os, card.version);
            case NEEDS_CORE: return c.getString(R.string.store_state_needs_core);
            case RESTART: return Restart.live() ? c.getString(R.string.store_state_restart_live, c.getString(R.string.lumen_restart_now))
                    : c.getString(R.string.store_state_restart);
            case REFUSED: return c.getString(R.string.store_state_refused);
            default: return state(c, card);
        }
    }

    static int stateIcon(Card.State s) {
        switch (s) {
            case INSTALLED: case BUILT_IN: return R.drawable.lumen_ic_check_circle;
            case UPDATE: return R.drawable.lumen_ic_upgrade;
            case OFF: return R.drawable.lumen_ic_toggle_off;
            case RESTART: return R.drawable.lumen_ic_refresh;
            case NEEDS_OS: case NEEDS_CORE: return R.drawable.lumen_ic_warning;
            case REFUSED: case FAILED: return R.drawable.lumen_ic_error;
            case DOWNLOADING: case INSTALLING: case REMOVING: return R.drawable.lumen_ic_progress;
            default: return R.drawable.lumen_ic_install;
        }
    }

    static int stateColor(Palette p, Card.State s) {
        switch (s) {
            case INSTALLED: case BUILT_IN: return p.ok;
            case UPDATE: case RESTART: return p.accentOnBg;
            case NEEDS_OS: case NEEDS_CORE: return p.warn;
            case REFUSED: case FAILED: return p.error;
            case DOWNLOADING: case INSTALLING: return p.text1;
            default: return p.text2;
        }
    }

    /** The day of a version as a card has the room for it: "Updated Dec 31", "New version · Dec 31" while it is new, and digits for a day of another year. */
    static String dayShort(Context c, Released r) {
        return c.getString(r.recent() ? R.string.store_card_new : R.string.store_updated, date(c, r, r.withYear() ? "yMd" : "dMMM"));
    }

    /** "Updated December 31", with the year when it has to be said. */
    static String day(Context c, Released r) {
        return c.getString(R.string.store_updated, date(c, r, r.withYear() ? "yMMMMd" : "dMMMM"));
    }

    /** The {@code parts} of the day, in the order and the words of the user's language. */
    private static String date(Context c, Released r, String parts) {
        Locale l = c.getResources().getConfiguration().getLocales().get(0);
        return new SimpleDateFormat(DateFormat.getBestDateTimePattern(l, parts), l).format(new Date(r.at()));
    }

    /** The label of a tab. */
    static String tab(Context c, Shelf.Tab t) {
        if (t.kind == Shelf.Tab.Kind.ALL) return c.getString(R.string.store_tab_all);
        if (t.kind == Shelf.Tab.Kind.UPDATES) return c.getString(R.string.store_tab_updates);
        return category(c, t.category);
    }

    static String category(Context c, Catalog.Category k) {
        switch (k) {
            case APPS: return c.getString(R.string.lumen_apps);      // the apps the Store installs
            case PICTURE: return c.getString(R.string.store_cat_picture);
            case SOUND: return c.getString(R.string.store_cat_sound);
            case STEREO: return c.getString(R.string.store_cat_3d);
            case CONTROL: return c.getString(R.string.store_cat_control);
            case SYSTEM: return c.getString(R.string.store_cat_system);
            default: return c.getString(R.string.store_cat_other);
        }
    }

    /** The glyph on a module's tile: the lumen-icons glyph its catalog entry names, else its category's. */
    static int icon(Context c, Catalog.Module m) {
        if (!m.icon.isEmpty()) {
            int id = c.getResources().getIdentifier("lumen_ic_" + m.icon, "drawable", c.getPackageName());
            if (id != 0) return id;
        }
        return icon(m.category);
    }

    /** The glyph of a category (its tile when the entry names none). */
    static int icon(Catalog.Category k) {
        switch (k) {
            case APPS: return R.drawable.lumen_ic_apps;
            case PICTURE: return R.drawable.lumen_ic_picture_mode;
            case SOUND: return R.drawable.lumen_ic_sound_format;
            case STEREO: return R.drawable.lumen_ic_3d;
            case CONTROL: return R.drawable.lumen_ic_remote;
            case SYSTEM: return R.drawable.lumen_ic_memory;
            default: return R.drawable.lumen_ic_tiles;
        }
    }

    /** The name of the menu page of a rows.tsv section (the Lumen menu's own sections; another one: the category). */
    static String page(Context c, String section, Catalog.Category k) {
        if ("picture".equals(section)) return c.getString(R.string.store_cat_picture);
        if ("sound".equals(section)) return c.getString(R.string.store_cat_sound);
        if ("general".equals(section)) return c.getString(R.string.store_page_general);
        if ("developer".equals(section)) return c.getString(R.string.store_page_developer);
        return category(c, k);
    }

    /** A size as the system writes it in the user's language ("66 kB", "66 КБ"). */
    static String size(Context c, long bytes) {
        return Formatter.formatShortFileSize(c, bytes);
    }

    /** The catalog name without its beta mark, in the app's language. */
    static String name(Catalog.Module m, String lang) {
        return Shelf.plainName(m.name(lang));
    }
}
