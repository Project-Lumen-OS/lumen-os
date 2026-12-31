// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import android.content.Context;
import android.graphics.Bitmap;
import android.text.TextUtils;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.moduleapi.ModuleRows;
import org.lumen.ui.Palette;
import org.lumen.ui.theme.Ui;

/**
 * The passport of the focused card, right of the grid: tile, name, author and beta tag, the state with version and
 * size, what the module does and its art (when it has one), the menu row it adds with its control and
 * where that row may be pinned. Rebuilt when the focus moves and when an art picture arrives.
 */
final class PassportView extends LinearLayout {
    private final Palette pal;
    private final String lang;

    PassportView(Context c, Palette p, String lang) {
        super(c);
        this.pal = p;
        this.lang = lang;
        setOrientation(VERTICAL);
        int ph = Ui.px(c, StoreStyle.PASS_PAD_H), pv = Ui.px(c, StoreStyle.PASS_PAD_V);
        setPaddingRelative(ph, pv, ph, pv);
        setBackground(StoreStyle.round(c, p.surface, StoreStyle.PASS_RADIUS));
        setFocusable(false);
        setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
    }

    /** What the Store has of a module besides the catalog: its art's picture and the day of its newest version once fetched, whether Core pins module rows. */
    interface Extras {
        /** The checked picture of {@code a}, or null (none named, not fetched yet, refused). */
        Bitmap art(Catalog.Art a);

        /** True when the unit's Lumen Core serves module rows (its OP_INFO lists the rows capability). */
        boolean coreRows();

        /** When the newest version of {@code o} for this unit came out, or null (the server has not said it). */
        Released released(Access.Offer o);
    }

    void show(Card card, ModulePackage mp, Extras x) {
        removeAllViews();
        setVisibility(card == null ? INVISIBLE : VISIBLE);    // no card (an empty tab, an empty catalog): no panel
        if (card == null) return;
        Context c = getContext();
        Catalog.Module m = card.module();
        LinearLayout head = Widgets.row(c);
        int is = Ui.px(c, StoreStyle.PASS_ICON);
        head.addView(Widgets.tile(c, pal, Looks.icon(c, m), StoreStyle.PASS_ICON, StoreStyle.PASS_ICON_RADIUS),
                new LayoutParams(is, is));
        LinearLayout names = Widgets.column(c);
        TextView name = StoreStyle.text(c, StoreStyle.PASS_NAME, pal.text1);
        name.setText(Looks.name(m, lang));
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        names.addView(name);
        names.addView(by(c, pal, m, lang), Widgets.below(c, Widgets.WRAP, Widgets.WRAP, StoreStyle.BY_GAP));
        head.addView(names, Widgets.after(c, 0, Widgets.WRAP, StoreStyle.PASS_HEAD_GAP));
        ((LayoutParams) names.getLayoutParams()).weight = 1f;
        addView(head, new LayoutParams(Widgets.MATCH, Widgets.WRAP));

        LinearLayout meta = Widgets.state(c, pal, card, card.state != Card.State.RESTART);     // which button restarts is said beside it, on the page
        String facts = facts(c, card);
        if (!facts.isEmpty()) {
            TextView f = StoreStyle.text(c, StoreStyle.META, pal.text3);
            f.setText(facts);
            f.setSingleLine(true);
            f.setEllipsize(TextUtils.TruncateAt.END);
            meta.addView(f, Widgets.after(c, Widgets.WRAP, Widgets.WRAP, StoreStyle.STATE_GAP));
        }
        addView(meta, Widgets.below(c, Widgets.MATCH, Widgets.WRAP, StoreStyle.BLOCK_GAP));

        String about = m.summary(lang);
        Bitmap art = x.art(m.art(card.offer.build));
        if (!about.isEmpty()) {
            TextView t = StoreStyle.text(c, StoreStyle.BODY, pal.text2);
            t.setText(about);
            t.setMaxLines(art == null ? DESC_LINES : StoreStyle.ART_DESC_LINES);
            t.setEllipsize(TextUtils.TruncateAt.END);
            addView(t, Widgets.below(c, Widgets.MATCH, Widgets.WRAP, StoreStyle.TEXT_GAP));
        }
        if (art != null) {                                    // the room the rows below leave (ArtView squeezes into it)
            LayoutParams lp = Widgets.below(c, Widgets.MATCH, 0, StoreStyle.ART_GAP);
            lp.weight = 1f;
            addView(new ArtView(c, art), lp);
        }
        ModuleRows.Row r = mp.row();
        if (m.kind == Catalog.Kind.MODULE || r != null) {
            addView(where(c, pal, card, mp, lang, true), Widgets.below(c, Widgets.MATCH, Widgets.WRAP, StoreStyle.BLOCK_GAP));
            LinearLayout pins = pins(c, pal, r, x.coreRows());
            if (pins != null) addView(pins, Widgets.below(c, Widgets.MATCH, Widgets.WRAP, StoreStyle.PINS_TOP));
        }
    }

    /** At most this many lines of what the module does (the passport has a fixed height). */
    static final int DESC_LINES = 6;

    /** "Lumen · free" and the beta tag. */
    static LinearLayout by(Context c, Palette p, Catalog.Module m, String lang) {
        LinearLayout l = Widgets.row(c);
        TextView t = StoreStyle.text(c, StoreStyle.META, p.text3);
        t.setText(c.getString(R.string.store_by_free, m.developer));
        t.setSingleLine(true);
        l.addView(t);
        if (Shelf.beta(m.name(lang))) l.addView(Widgets.tag(c, p), Widgets.after(c, Widgets.WRAP, Widgets.WRAP, StoreStyle.STATE_GAP));
        return l;
    }

    /** "· version 2.0 · 66 kB" after the state: the offered build's, the installed version, or nothing. */
    static String facts(Context c, Card card) {
        Catalog.Build b = card.offer.build;
        switch (card.state) {
            case NEEDS_OS: case REFUSED: return "";
            case UPDATE: return "· " + Looks.size(c, b.size);
            case INSTALLED: case BUILT_IN: case OFF:
                return card.version.isEmpty() ? "" : "· " + c.getString(R.string.store_version, card.version);
            default:
                return b == null ? "" : "· " + c.getString(R.string.store_version, b.versionName) + " · " + Looks.size(c, b.size);
        }
    }

    /** The menu row preview of a card (passport: "Where it appears: «Picture»"; page: the page and a note). */
    static MenuPreview where(Context c, Palette p, Card card, ModulePackage mp, String lang, boolean passport) {
        Catalog.Module m = card.module();
        ModuleRows.Row r = mp.row();
        boolean own = r != null && mp.own();                 // the installed module's row, in its own words
        String page = Looks.page(c, r == null ? null : r.section, m.category);
        String title = own ? mp.text(r.title, Looks.name(m, lang)) : Looks.name(m, lang);
        String head = passport ? c.getString(own ? R.string.store_where_now : R.string.store_where_will, page) : page;
        String note = passport ? "" : c.getString(own ? R.string.store_now : R.string.store_after_install);
        return new MenuPreview(c, p, head, note, Looks.icon(c, m), title, r, r == null ? "" : mp.value(r));
    }

    /**
     * "To the quick menu", "To a remote key": where the row may go (rows.tsv pin) on this unit (its Core serves module
     * rows, RowPreview.pin); null when nowhere.
     */
    static LinearLayout pins(Context c, Palette p, ModuleRows.Row r, boolean coreRows) {
        boolean quick = RowPreview.pin(r, ModuleRows.Pin.QUICK, coreRows), keys = RowPreview.pin(r, ModuleRows.Pin.KEYS, coreRows);
        if (!quick && !keys) return null;
        LinearLayout l = Widgets.row(c);
        l.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        if (quick) l.addView(Widgets.line(c, R.drawable.lumen_ic_pin, p.text2, StoreStyle.STATE_ICON,
                c.getString(R.string.store_pin_quick), StoreStyle.META, p.text2, StoreStyle.STATE_GAP));
        if (keys) l.addView(Widgets.line(c, R.drawable.lumen_ic_remote, p.text2, StoreStyle.STATE_ICON,
                c.getString(R.string.store_pin_keys), StoreStyle.META, p.text2, StoreStyle.STATE_GAP),
                Widgets.after(c, Widgets.WRAP, Widgets.WRAP, quick ? StoreStyle.PINS_GAP : 0));
        return l;
    }
}
