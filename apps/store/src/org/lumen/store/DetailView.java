// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import android.content.Context;
import android.graphics.Bitmap;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

import org.lumen.moduleapi.ModuleRows;
import org.lumen.ui.Palette;
import org.lumen.ui.page.PillButton;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

/**
 * A module's page (option A): the way back, the tile, name and author with the installed and offered versions, the
 * buttons (Actions) or, while an install or update runs or after it failed, its steps with the bar; below three
 * columns: what it does with the module's art, its row in the menu with its control and where it may
 * be pinned, what is new in the offered build (what comes next while it installs) and the facts (oldest Lumen OS, size,
 * signature, the file's sha256). Its Install or Update button is the user's confirmation of exactly that build.
 * It stays the page of its module for as long as it is open, and is shown again with everything that the Engine tells of.
 */
final class DetailView extends FrameLayout {
    interface Listener {
        void act(Actions.Action a, Card card);
    }

    private final Palette pal;
    private final String lang;
    private final PassportView.Extras extras;
    private final Listener listener;
    /** The buttons, and before them the steps while there are some. */
    private final LinearLayout block, buttons;
    /** What it shows now. */
    private Card card;
    /** What moves while a file is on its way. */
    private TextView running;
    private Bar bar;

    DetailView(Context c, Palette p, String lang, Card card, PassportView.Extras ex, Listener l) {
        super(c);
        this.pal = p;
        this.lang = lang;
        this.extras = ex;
        this.listener = l;
        setBackground(ShowcaseView.field(c, p));
        setClipChildren(false);
        setClipToPadding(false);
        block = Widgets.row(c);
        block.setClipChildren(false);
        buttons = Widgets.row(c);
        buttons.setClipChildren(false);
        buttons.setClipToPadding(false);
        block.addView(buttons);
        addView(block);
        show(card);
    }

    /** The package whose page it is. */
    String pkg() { return card.pkg(); }

    /** Shows {@code now}. Everything is made anew but the buttons that stay, and with them the focus: it never goes to another one by itself while its own is there. */
    void show(Card now) {
        if (goesOn(now)) return;
        Catalog.Build before = card == null ? null : card.offer.build;
        card = now;
        running = null;
        bar = null;
        Context c = getContext();
        Palette p = pal;
        ModulePackage mp = ModulePackage.of(c, card);
        Catalog.Module m = card.module();
        Steps.Step step = Steps.now(card);
        boolean steps = step != null || card.state == Card.State.REMOVING;
        boolean row = m.kind == Catalog.Kind.MODULE || mp.row() != null;   // an app has no menu row

        for (int i = getChildCount() - 1; i >= 0; i--) if (getChildAt(i) != block) removeViewAt(i);
        addView(crumb(c, p, m), 0, ShowcaseView.at(c, StoreStyle.SAFE_X, StoreStyle.SAFE_Y, StoreStyle.CONTENT_W, StoreStyle.HEADER_H));
        addView(hero(c, p, card, lang, steps, extras.released(card.offer)), 1, ShowcaseView.at(c, StoreStyle.SAFE_X, StoreStyle.HERO_Y, StoreStyle.CONTENT_W, StoreStyle.HERO_H));

        if (block.getChildAt(0) != buttons) block.removeViewAt(0);
        if (steps) {
            block.addView(progress(c, p, card, step, row), 0, new LinearLayout.LayoutParams(0, Widgets.WRAP, 1f));
            buttons.setLayoutParams(Widgets.after(c, Widgets.WRAP, Widgets.WRAP, StoreStyle.STEPS_BUTTON_GAP));
            LayoutParams lp = ShowcaseView.at(c, StoreStyle.SAFE_X, StoreStyle.STEPS_Y, StoreStyle.CONTENT_W, StoreStyle.STEPS_H);
            lp.height = Widgets.WRAP;                                      // the reason of a failure takes one line more (COLS_Y_FAILED)
            block.setLayoutParams(lp);
            block.setMinimumHeight(Ui.px(c, StoreStyle.STEPS_H));
        } else {
            buttons.setLayoutParams(new LinearLayout.LayoutParams(0, Widgets.WRAP, 1f));
            block.setLayoutParams(ShowcaseView.at(c, StoreStyle.SAFE_X, StoreStyle.BUTTONS_Y, StoreStyle.CONTENT_W, StoreStyle.BUTTON_H));
            block.setMinimumHeight(0);
            View rule = new View(c);
            rule.setBackgroundColor(p.panelLine);
            ShowcaseView.place(this, rule, StoreStyle.SAFE_X, StoreStyle.RULE_Y, StoreStyle.CONTENT_W, StoreStyle.RULE_H);
        }
        buttons(Actions.of(card, mp.facts), before);

        int y = !steps ? StoreStyle.COLS_Y : card.state == Card.State.FAILED ? StoreStyle.COLS_Y_FAILED : StoreStyle.COLS_Y_STEPS;
        int h = org.lumen.ui.Grid.H - StoreStyle.BOTTOM - y;     // the columns end at the bottom safe line
        int x = StoreStyle.SAFE_X;
        ShowcaseView.place(this, about(c, p, m, lang, extras.art(m.art(card.offer.build))), x, y, StoreStyle.COL_W, h);
        x += StoreStyle.COL_W + StoreStyle.COL_GAP;
        if (row) {                                        // an app has no menu row: its facts take the column
            ShowcaseView.place(this, where(c, p, card, mp, lang, extras.coreRows()), x, y, StoreStyle.COL_W, h);
            x += StoreStyle.COL_W + StoreStyle.COL_GAP;
        }
        ShowcaseView.place(this, facts(c, p, card, lang, steps, mp, row), x, y, StoreStyle.CONTENT_W + StoreStyle.SAFE_X - x, h);
    }

    /** The way back: the Store, then the category. */
    private static LinearLayout crumb(Context c, Palette p, Catalog.Module m) {
        LinearLayout crumb = Widgets.row(c);
        crumb.addView(Widgets.line(c, R.drawable.lumen_ic_arrow_back, p.text3, StoreStyle.CRUMB_ICON,
                c.getString(R.string.store_title), StoreStyle.META, p.text3, StoreStyle.CRUMB_GAP));
        crumb.addView(Widgets.line(c, R.drawable.lumen_ic_chevron_right, p.text3, StoreStyle.STATE_ICON,
                Looks.category(c, m.category), StoreStyle.META, p.text3, StoreStyle.CRUMB_GAP),
                Widgets.after(c, Widgets.WRAP, Widgets.WRAP, StoreStyle.CRUMB_GAP));
        return crumb;
    }

    /** The tile, the name, who made it, and what is installed or offered. While an operation runs, the version and the size in place of that. */
    private static LinearLayout hero(Context c, Palette p, Card card, String lang, boolean steps, Released released) {
        Catalog.Module m = card.module();
        LinearLayout hero = Widgets.row(c);
        int hs = Ui.px(c, StoreStyle.HERO_ICON);
        hero.addView(Widgets.tile(c, p, Looks.icon(c, m), StoreStyle.HERO_ICON, StoreStyle.HERO_RADIUS),
                new LinearLayout.LayoutParams(hs, hs));
        LinearLayout names = Widgets.column(c);
        LinearLayout nameRow = Widgets.row(c);
        TextView nt = StoreStyle.text(c, StoreStyle.HERO, p.text1);
        nt.setText(Looks.name(m, lang));
        nt.setSingleLine(true);
        nt.setEllipsize(TextUtils.TruncateAt.END);
        nameRow.addView(nt, new LinearLayout.LayoutParams(Widgets.WRAP, Widgets.WRAP, 1f));
        if (Shelf.beta(m.name(lang))) {
            nameRow.addView(Widgets.tag(c, p), Widgets.after(c, Widgets.WRAP, Widgets.WRAP, StoreStyle.CHIPS_GAP));
        }
        ((LinearLayout.LayoutParams) nt.getLayoutParams()).weight = 0f;
        names.addView(nameRow);
        TextView by = StoreStyle.text(c, StoreStyle.HERO_BY, p.text2);
        String byLine = c.getString(R.string.store_by_free, m.developer);
        if (steps && card.offer.build != null) {
            Catalog.Build b = card.offer.build;
            byLine += " · " + c.getString(R.string.store_version, b.versionName) + " · " + Looks.size(c, b.size);
        }
        by.setText(byLine);
        by.setSingleLine(true);
        names.addView(by, Widgets.below(c, Widgets.WRAP, Widgets.WRAP, StoreStyle.HERO_BY_GAP));
        if (!steps) names.addView(chips(c, p, card, released), Widgets.below(c, Widgets.WRAP, Widgets.WRAP, StoreStyle.HERO_BY_GAP));
        hero.addView(names, Widgets.after(c, 0, Widgets.WRAP, StoreStyle.HERO_GAP));
        ((LinearLayout.LayoutParams) names.getLayoutParams()).weight = 1f;
        hero.setGravity(Gravity.CENTER_VERTICAL);
        return hero;
    }

    /** The same download has gone on: only its number and its bar are other ones. False: there is more to show. */
    private boolean goesOn(Card now) {
        if (bar == null || card.state != Card.State.DOWNLOADING || now.state != card.state
                || now.offer.build.versionCode != card.offer.build.versionCode) return false;
        card = now;
        running.setText(Looks.state(getContext(), now));
        bar.to(Steps.progress(now));
        return true;
    }

    /** "Installed 1.1" and "Available 1.2 · 58 kB", or the state line of an entry that is not installed; then when the newest version came out. */
    private static LinearLayout chips(Context c, Palette p, Card card, Released released) {
        LinearLayout l = Widgets.row(c);
        Catalog.Build b = card.offer.build;
        boolean installed = card.installed();
        if (installed && !card.have.isEmpty()) {            // "Installed 1.1", then an update's "Available 1.2"
            l.addView(Widgets.line(c, R.drawable.lumen_ic_check_circle, p.ok, StoreStyle.STATE_ICON,
                    c.getString(R.string.store_installed_version, card.have), StoreStyle.STATE, p.ok, StoreStyle.STATE_GAP));
        }
        if (card.state == Card.State.UPDATE && b != null) {
            l.addView(Widgets.line(c, Looks.stateIcon(card.state), p.accentOnBg, StoreStyle.STATE_ICON,
                    c.getString(R.string.store_available_version, b.versionName, Looks.size(c, b.size)), StoreStyle.STATE,
                    p.accentOnBg, StoreStyle.STATE_GAP), l.getChildCount() == 0 ? new LinearLayout.LayoutParams(Widgets.WRAP,
                    Widgets.WRAP) : Widgets.after(c, Widgets.WRAP, Widgets.WRAP, StoreStyle.CHIPS_GAP));
        } else if (l.getChildCount() == 0) {
            l.addView(Widgets.state(c, p, card, true));
        }
        if (released != null) {
            l.addView(Widgets.line(c, 0, 0, 0, Looks.day(c, released), StoreStyle.META, p.text3, 0), Widgets.after(c, Widgets.WRAP, Widgets.WRAP, StoreStyle.CHIPS_GAP));
        }
        return l;
    }

    /**
     * The buttons of {@code actions}. The focus stays on what it was on, also when another button comes before it, for the first one may install something. It goes to the first one
     * on a new page, and when its own is gone. {@code before}: the build that the page has named until now.
     */
    private void buttons(List<Actions.Action> actions, Catalog.Build before) {
        View focus = buttons.getFocusedChild();
        Object had = focus == null ? null : focus.getTag();
        float size = focus == null ? 1f : focus.getScaleX();
        Widgets.keep(buttons, actions, (v, a) -> v.getTag() == a && ((PillButton) v).role == role(a, actions), a -> button(a, role(a, actions)),
                Ui.px(getContext(), StoreStyle.BUTTON_H), StoreStyle.BUTTON_GAP);
        // a press that began over one build does not confirm another one
        boolean other = !Access.confirmLine(before).equals(Access.confirmLine(card.offer.build));
        for (int i = 0; i < actions.size(); i++) {
            PillButton b = (PillButton) buttons.getChildAt(i);
            b.setText(label(getContext(), actions.get(i), card));
            if (other) b.setPressed(false);
        }
        View first = buttons.getChildAt(0), same = had == null ? null : buttons.findViewWithTag(had);
        if (had == null) {
            first.post(first::requestFocus);
        } else if (same == null) {
            first.requestFocus();
        } else if (same != focus) {                       // the same button with another look at rest: it goes on from the size that the one before it had
            same.setScaleX(size);
            same.setScaleY(size);
            same.requestFocus();
        }
    }

    private static PillButton.Role role(Actions.Action a, List<Actions.Action> all) {
        return a == Actions.Action.REMOVE ? PillButton.Role.DESTRUCTIVE : a == all.get(0) ? PillButton.Role.PRIMARY : PillButton.Role.SECONDARY;
    }

    private PillButton button(Actions.Action a, PillButton.Role role) {
        PillButton b = new PillButton(getContext(), pal, "", role, StoreStyle.BUTTON_ZOOM).icon(icon(a));
        b.setTag(a);
        b.setOnClickListener(x -> listener.act(a, card));
        return b;
    }

    static int icon(Actions.Action a) {
        switch (a) {
            case INSTALL: return R.drawable.lumen_ic_install;
            case UPDATE: case UPDATE_CORE: return R.drawable.lumen_ic_upgrade;
            case RESTART: return R.drawable.lumen_ic_refresh;
            case ENABLE: return R.drawable.lumen_ic_power;
            case DISABLE: return R.drawable.lumen_ic_toggle_off;
            case OPEN: return R.drawable.lumen_ic_picture_mode;
            case PIN_QUICK: return R.drawable.lumen_ic_pin;
            case PIN_KEY: return R.drawable.lumen_ic_remote;
            case REMOVE: return R.drawable.lumen_ic_delete;
            case CANCEL: return R.drawable.lumen_ic_close;
            default: return R.drawable.lumen_ic_arrow_back;
        }
    }

    static String label(Context c, Actions.Action a, Card card) {
        boolean again = Actions.again(card);
        switch (a) {
            case INSTALL: return c.getString(again ? R.string.store_action_retry : R.string.store_action_install);
            case UPDATE: return again ? c.getString(R.string.store_action_retry)
                    : c.getString(R.string.store_state_update, card.offer.build.versionName);
            case UPDATE_CORE: return c.getString(R.string.store_action_update_core);
            case RESTART: return c.getString(R.string.lumen_restart_now);
            case ENABLE: return c.getString(R.string.lumen_turn_on);
            case DISABLE: return c.getString(R.string.lumen_turn_off);
            case OPEN: return c.getString(R.string.store_action_open);
            case PIN_QUICK: return c.getString(R.string.store_pin_quick);
            case PIN_KEY: return c.getString(R.string.store_pin_keys);
            case REMOVE: return c.getString(R.string.store_action_remove);
            case CANCEL: return c.getString(R.string.lumen_cancel);
            default: return c.getString(R.string.lumen_back);
        }
    }

    /** The install steps: title and "step N of M", the bar, the steps with their marks (or why it failed). */
    private LinearLayout progress(Context c, Palette p, Card card, Steps.Step step, boolean menuRow) {
        boolean failed = card.state == Card.State.FAILED;
        LinearLayout col = Widgets.column(c);
        LinearLayout head = Widgets.row(c);
        head.setGravity(Gravity.BOTTOM);
        TextView title = running = StoreStyle.text(c, StoreStyle.PROGRESS, failed ? p.error : p.text1);
        // a failure says where it stopped ("The file did not pass the Lumen signature check."), else the running state
        title.setText(failed ? why(c, card) : Looks.state(c, card));
        title.setSingleLine(!failed);
        if (failed) title.setMaxLines(2);          // the reason may name a file
        title.setEllipsize(TextUtils.TruncateAt.END);
        head.addView(title, new LinearLayout.LayoutParams(0, Widgets.WRAP, 1f));
        if (step != null && !failed) {
            TextView n = StoreStyle.text(c, StoreStyle.TAB, p.text2);
            n.setText(c.getString(R.string.store_step_of, Steps.number(step), Steps.of(menuRow).size()));
            head.addView(n, Widgets.after(c, Widgets.WRAP, Widgets.WRAP, StoreStyle.STATE_GAP));
        }
        col.addView(head, new LinearLayout.LayoutParams(Widgets.MATCH, Widgets.WRAP));
        bar = new Bar(c, p, card.state == Card.State.REMOVING ? Steps.INSTALLING : Steps.progress(card));
        col.addView(bar,
                Widgets.below(c, Widgets.MATCH, Ui.px(c, StoreStyle.BAR_H), StoreStyle.BAR_GAP));
        if (card.state == Card.State.REMOVING) return col;
        LinearLayout row = Widgets.row(c);
        for (Steps.Step s : Steps.of(menuRow)) {
            row.addView(line(c, p, s, Steps.mark(s, step, failed), card.offer.build),
                    Widgets.after(c, Widgets.WRAP, Widgets.WRAP, row.getChildCount() == 0 ? 0 : StoreStyle.STEPS_GAP));
        }
        col.addView(row, Widgets.below(c, Widgets.MATCH, Widgets.WRAP, StoreStyle.STEPS_TOP));
        return col;
    }

    /** One step with its mark. */
    private static LinearLayout line(Context c, Palette p, Steps.Step s, Steps.Mark mark, Catalog.Build b) {
        int icon = switch (mark) {
            case DONE -> R.drawable.lumen_ic_check_circle;
            case NOW -> R.drawable.lumen_ic_progress;
            case FAILED -> R.drawable.lumen_ic_error;
            case WAITING -> R.drawable.lumen_ic_pending;
        };
        int color = switch (mark) {
            case DONE -> p.text2;
            case NOW -> p.text1;
            case FAILED -> p.error;
            case WAITING -> p.text3;
        };
        boolean done = mark == Steps.Mark.DONE;
        String text = switch (s) {
            case DOWNLOAD -> done && b != null ? c.getString(R.string.store_step_downloaded, Looks.size(c, b.size)) : c.getString(R.string.store_step_download);
            case CHECK -> c.getString(done ? R.string.store_step_checked : R.string.store_step_check);
            case INSTALL -> c.getString(R.string.store_step_install);
            case ROW -> c.getString(R.string.store_step_row);
        };
        return Widgets.line(c, icon, done ? p.ok : color, StoreStyle.STATE_ICON, text, StoreStyle.STEP, color, StoreStyle.STATE_GAP);
    }

    static String why(Context c, Card card) {
        Catalog.Build b = card.offer.build;
        switch (card.why) {
            case DOWNLOAD: return c.getString(R.string.store_offline_none);
            case STICK: return b == null ? c.getString(R.string.store_failed) : c.getString(R.string.store_why_stick, b.file());
            case SPACE: return c.getString(R.string.store_why_space);
            case CHECK: return c.getString(R.string.store_why_check);
            case SWITCH: return c.getString(R.string.store_failed);
            case INSTALL: return c.getString(R.string.store_why_install);
            case REMOVE: return c.getString(R.string.store_why_remove);
            default: return c.getString(R.string.store_failed);
        }
    }

    private static LinearLayout about(Context c, Palette p, Catalog.Module m, String lang, Bitmap art) {
        LinearLayout col = Widgets.column(c);
        col.addView(section(c, p, c.getString(R.string.store_sec_about)));
        TextView t = StoreStyle.text(c, StoreStyle.BODY, p.text2);
        t.setText(m.summary(lang));
        col.addView(t, Widgets.below(c, Widgets.MATCH, Widgets.WRAP, StoreStyle.SECTION_GAP));
        if (art != null) col.addView(new ArtView(c, art), Widgets.below(c, Widgets.MATCH, Widgets.WRAP, StoreStyle.ART_GAP));
        return col;
    }

    private static LinearLayout where(Context c, Palette p, Card card, ModulePackage mp, String lang, boolean coreRows) {
        LinearLayout col = Widgets.column(c);
        ModuleRows.Row r = mp.row();
        boolean own = r != null && mp.own();
        col.addView(section(c, p, c.getString(own ? R.string.store_sec_where : R.string.store_sec_where_will)));
        col.addView(PassportView.where(c, p, card, mp, lang, false), Widgets.below(c, Widgets.MATCH, Widgets.WRAP, StoreStyle.SECTION_GAP));
        LinearLayout pins = PassportView.pins(c, p, r, coreRows);
        if (pins != null) col.addView(pins, Widgets.below(c, Widgets.MATCH, Widgets.WRAP, StoreStyle.PINS_TOP));
        TextView note = StoreStyle.text(c, StoreStyle.META, p.text3);
        note.setText(c.getString(own ? R.string.store_note_installed : R.string.store_note_available));
        col.addView(note, Widgets.below(c, Widgets.MATCH, Widgets.WRAP, StoreStyle.BLOCK_GAP));
        return col;
    }

    private static LinearLayout facts(Context c, Palette p, Card card, String lang, boolean steps, ModulePackage mp,
            boolean menuRow) {
        LinearLayout col = Widgets.column(c);
        Catalog.Build b = card.offer.build;
        List<String> news = b == null ? java.util.Collections.emptyList() : b.changes(lang);
        if (steps && card.state != Card.State.FAILED) {        // nothing comes next after a failure but another try
            col.addView(section(c, p, c.getString(R.string.store_sec_next)));
            ModuleRows.Row r = mp.row();
            String page = Looks.page(c, r == null ? null : r.section, card.module().category);
            List<String> next = new java.util.ArrayList<>();
            if (menuRow) next.add(c.getString(R.string.store_next_row, page));      // an app has no row to name
            next.add(c.getString(R.string.store_next_updates));
            next.add(c.getString(R.string.store_next_remove));
            bullets(c, p, col, next);
        } else if (!news.isEmpty() && card.state != Card.State.NEEDS_OS) {
            col.addView(section(c, p, c.getString(R.string.store_sec_new, b.versionName)));
            bullets(c, p, col, news);
        }
        boolean top = col.getChildCount() == 0;
        col.addView(section(c, p, c.getString(R.string.store_sec_facts)),
                Widgets.below(c, Widgets.MATCH, Widgets.WRAP, top ? 0 : StoreStyle.COL_GAP / 2));
        LinearLayout table = Widgets.column(c);
        // here it has room, however many buttons stand beside the reason
        if (b != null && card.why == Card.Why.STICK) fact(c, p, table, R.string.store_fact_file, b.file(), 0);
        if (b != null) fact(c, p, table, R.string.store_fact_needs, c.getString(R.string.store_fact_needs_value, b.minOs), 0);
        if (b != null && !steps) fact(c, p, table, R.string.store_fact_size, Looks.size(c, b.size), 0);
        fact(c, p, table, R.string.store_fact_author, card.module().developer, 0);
        if (b != null) fact(c, p, table, R.string.store_fact_signature, c.getString(R.string.store_fact_signed),
                R.drawable.lumen_ic_verified);
        // the file's sha256 before its Install or Update button (version, what is new and the hash)
        if (b != null && !steps) fact(c, p, table, R.string.store_fact_sha256, Access.confirmLine(b), 0, 3);
        col.addView(table, Widgets.below(c, Widgets.MATCH, Widgets.WRAP, StoreStyle.SECTION_GAP));
        Access.Kept kept = card.offer.kept;
        if (kept != Access.Kept.NONE && !card.offer.removable) {
            TextView k = StoreStyle.text(c, StoreStyle.META, p.text3);
            k.setText(c.getString(kept == Access.Kept.REQUIRED ? R.string.store_keep_required : R.string.store_keep_built_in));
            col.addView(k, Widgets.below(c, Widgets.MATCH, Widgets.WRAP, StoreStyle.BLOCK_GAP));
        }
        return col;
    }

    private static void fact(Context c, Palette p, LinearLayout table, int label, String value, int icon) {
        fact(c, p, table, label, value, icon, 2);
    }

    private static void fact(Context c, Palette p, LinearLayout table, int label, String value, int icon, int lines) {
        LinearLayout r = Widgets.row(c);
        r.setGravity(Gravity.TOP);
        TextView l = StoreStyle.text(c, StoreStyle.META, p.text3);
        l.setText(c.getString(label));
        l.setMinWidth(Ui.px(c, StoreStyle.FACT_LABEL_W));
        r.addView(l);
        LinearLayout v = Widgets.line(c, icon, p.ok, StoreStyle.STATE_ICON, value, StoreStyle.FACT, p.text1, StoreStyle.STATE_GAP);
        TextView vt = (TextView) v.getChildAt(v.getChildCount() - 1);
        vt.setSingleLine(false);                              // "Lumen OS 1.0.10-beta32 oder neuer" takes two lines
        vt.setMaxLines(lines);
        r.addView(v, Widgets.after(c, 0, Widgets.WRAP, StoreStyle.FACT_GAP));
        ((LinearLayout.LayoutParams) v.getLayoutParams()).weight = 1f;
        table.addView(r, table.getChildCount() == 0 ? new LinearLayout.LayoutParams(Widgets.MATCH, Widgets.WRAP)
                : Widgets.below(c, Widgets.MATCH, Widgets.WRAP, StoreStyle.FACT_ROW_GAP));
    }

    private static void bullets(Context c, Palette p, LinearLayout col, List<String> lines) {
        for (String s : lines) {
            LinearLayout r = Widgets.row(c);
            r.setGravity(Gravity.TOP);
            View dot = new View(c);
            dot.setBackground(StoreStyle.round(c, p.text3, Theme.Radius.PILL));
            LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(Ui.px(c, StoreStyle.BULLET), Ui.px(c, StoreStyle.BULLET));
            dp.topMargin = Ui.px(c, StoreStyle.BULLET_TOP);
            r.addView(dot, dp);
            TextView t = StoreStyle.text(c, StoreStyle.LIST, p.text2);
            t.setText(s);
            r.addView(t, Widgets.after(c, 0, Widgets.WRAP, StoreStyle.BULLET_PAD));
            ((LinearLayout.LayoutParams) t.getLayoutParams()).weight = 1f;
            col.addView(r, Widgets.below(c, Widgets.MATCH, Widgets.WRAP, StoreStyle.BULLET_GAP));
        }
    }

    private static TextView section(Context c, Palette p, String s) {
        TextView t = StoreStyle.text(c, StoreStyle.SECTION, p.text1);
        t.setText(s);
        return t;
    }

    /** The install bar: the track and the part done. */
    private static final class Bar extends View {
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final Palette pal;
        private float done;

        Bar(Context c, Palette p, float done) {
            super(c);
            this.pal = p;
            this.done = done;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void to(float done) {
            this.done = done;
            invalidate();
        }

        @Override
        protected void onDraw(android.graphics.Canvas cv) {
            float w = getWidth(), h = getHeight(), r = h / 2f;
            paint.setColor(pal.bgLow);
            cv.drawRoundRect(0, 0, w, h, r, r, paint);
            float fw = Math.max(h, w * done);
            boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
            paint.setColor(pal.text1);
            if (rtl) cv.drawRoundRect(w - fw, 0, w, h, r, r, paint);
            else cv.drawRoundRect(0, 0, fw, h, r, r, paint);
        }
    }
}
