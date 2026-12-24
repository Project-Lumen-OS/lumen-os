// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

import org.lumen.moduleapi.ModuleRows;
import org.lumen.ui.Palette;
import org.lumen.ui.theme.Curves;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

/**
 * A module's page (option A): the way back, the tile, name and author with the installed and offered versions, the
 * buttons (Actions) or, while an install or update runs or after it failed, its steps with the bar; below three
 * columns: what it does with the module's art (catalog format 3), its row in the menu with its control and where it may
 * be pinned, what is new in the offered build (what comes next while it installs) and the facts (oldest Lumen OS, size,
 * signature, the file's sha256). Its Install or Update button is the user's confirmation of exactly that build.
 */
final class DetailView extends FrameLayout {
    interface Listener {
        void act(Actions.Action a, Shelf.Card card);
    }

    DetailView(Context c, Palette p, String lang, Shelf.Card card, ModulePackage mp, PassportView.Extras ex, Listener l) {
        super(c);
        setBackground(ShowcaseView.field(c, p));
        setClipChildren(false);
        setClipToPadding(false);
        Catalog.Module m = card.module();
        String name = Looks.name(m, lang);

        LinearLayout crumb = Widgets.row(c);
        crumb.addView(Widgets.line(c, R.drawable.lumen_ic_arrow_back, p.text3, StoreStyle.CRUMB_ICON,
                c.getString(R.string.store_title), StoreStyle.META, p.text3, StoreStyle.CRUMB_GAP));
        crumb.addView(Widgets.line(c, R.drawable.lumen_ic_chevron_right, p.text3, StoreStyle.STATE_ICON,
                Looks.category(c, m.category), StoreStyle.META, p.text3, StoreStyle.CRUMB_GAP),
                Widgets.after(c, Widgets.WRAP, Widgets.WRAP, StoreStyle.CRUMB_GAP));
        ShowcaseView.place(this, crumb, StoreStyle.SAFE_X, StoreStyle.SAFE_Y, StoreStyle.CONTENT_W, StoreStyle.HEADER_H);

        Steps.Step step = Steps.now(card.item);
        boolean steps = step != null || card.state == Shelf.State.REMOVING;
        LinearLayout hero = Widgets.row(c);
        int hs = Ui.px(c, StoreStyle.HERO_ICON);
        hero.addView(Widgets.tile(c, p, Looks.icon(c, m), StoreStyle.HERO_ICON, StoreStyle.HERO_RADIUS),
                new LinearLayout.LayoutParams(hs, hs));
        LinearLayout names = Widgets.column(c);
        LinearLayout nameRow = Widgets.row(c);
        TextView nt = StoreStyle.text(c, StoreStyle.HERO, p.text1);
        nt.setText(name);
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
        if (steps && card.item.offer.build != null) {
            Catalog.Build b = card.item.offer.build;
            byLine += " · " + c.getString(R.string.store_version, b.versionName) + " · " + Looks.size(c, b.size);
        }
        by.setText(byLine);
        by.setSingleLine(true);
        names.addView(by, Widgets.below(c, Widgets.WRAP, Widgets.WRAP, StoreStyle.HERO_BY_GAP));
        if (!steps) names.addView(chips(c, p, card), Widgets.below(c, Widgets.WRAP, Widgets.WRAP, StoreStyle.HERO_BY_GAP));
        hero.addView(names, Widgets.after(c, 0, Widgets.WRAP, StoreStyle.HERO_GAP));
        ((LinearLayout.LayoutParams) names.getLayoutParams()).weight = 1f;
        hero.setGravity(Gravity.CENTER_VERTICAL);
        ShowcaseView.place(this, hero, StoreStyle.SAFE_X, StoreStyle.HERO_Y, StoreStyle.CONTENT_W, StoreStyle.HERO_H);

        List<Actions.Action> actions = Actions.of(card.item, mp.facts);
        LinearLayout buttons = buttons(c, p, card, actions, l);
        boolean row = m.kind == Catalog.Kind.MODULE || mp.row() != null;   // an app (format 4) has no menu row
        if (steps) {
            LinearLayout block = Widgets.row(c);
            block.setClipChildren(false);
            block.addView(progress(c, p, card, step, row), new LinearLayout.LayoutParams(0, Widgets.WRAP, 1f));
            block.addView(buttons, Widgets.after(c, Widgets.WRAP, Widgets.WRAP, StoreStyle.STEPS_BUTTON_GAP));
            ShowcaseView.place(this, block, StoreStyle.SAFE_X, StoreStyle.STEPS_Y, StoreStyle.CONTENT_W, StoreStyle.STEPS_H);
        } else {
            ShowcaseView.place(this, buttons, StoreStyle.SAFE_X, StoreStyle.BUTTONS_Y, StoreStyle.CONTENT_W, StoreStyle.BUTTON_H);
            View rule = new View(c);
            rule.setBackgroundColor(p.panelLine);
            ShowcaseView.place(this, rule, StoreStyle.SAFE_X, StoreStyle.RULE_Y, StoreStyle.CONTENT_W, StoreStyle.RULE_H);
        }

        int y = steps ? StoreStyle.COLS_Y_STEPS : StoreStyle.COLS_Y;
        int h = org.lumen.ui.Grid.H - StoreStyle.BOTTOM - y;     // the columns end at the bottom safe line
        int x = StoreStyle.SAFE_X;
        ShowcaseView.place(this, about(c, p, m, lang, ex.art(m.art(card.item.offer.build))), x, y, StoreStyle.COL_W, h);
        x += StoreStyle.COL_W + StoreStyle.COL_GAP;
        if (row) {                                        // an app has no menu row: its facts take the column
            ShowcaseView.place(this, where(c, p, card, mp, lang, ex.coreRows()), x, y, StoreStyle.COL_W, h);
            x += StoreStyle.COL_W + StoreStyle.COL_GAP;
        }
        ShowcaseView.place(this, facts(c, p, card, lang, steps, mp, row), x, y, StoreStyle.CONTENT_W + StoreStyle.SAFE_X - x, h);
        View first = buttons.getChildAt(0);
        if (first != null) first.post(first::requestFocus);
    }

    /** "Installed 1.1" and "Available 1.2 · 58 kB", or the state line of an entry that is not installed. */
    private static LinearLayout chips(Context c, Palette p, Shelf.Card card) {
        LinearLayout l = Widgets.row(c);
        Catalog.Build b = card.item.offer.build;
        boolean installed = ShowcaseView.installed(card);
        if (installed && !card.item.have.isEmpty()) {            // "Installed 1.1", then an update's "Available 1.2"
            l.addView(Widgets.line(c, R.drawable.lumen_ic_check_circle, p.ok, StoreStyle.STATE_ICON,
                    c.getString(R.string.store_installed_version, card.item.have), StoreStyle.STATE, p.ok, StoreStyle.STATE_GAP));
        }
        if (card.state == Shelf.State.UPDATE && b != null) {
            l.addView(Widgets.line(c, Looks.stateIcon(card.state), p.accentOnBg, StoreStyle.STATE_ICON,
                    c.getString(R.string.store_available_version, b.versionName, Looks.size(c, b.size)), StoreStyle.STATE,
                    p.accentOnBg, StoreStyle.STATE_GAP), l.getChildCount() == 0 ? new LinearLayout.LayoutParams(Widgets.WRAP,
                    Widgets.WRAP) : Widgets.after(c, Widgets.WRAP, Widgets.WRAP, StoreStyle.CHIPS_GAP));
        } else if (l.getChildCount() == 0) {
            l.addView(Widgets.state(c, p, card, true));
        }
        return l;
    }

    private static LinearLayout buttons(Context c, Palette p, Shelf.Card card, List<Actions.Action> actions, Listener l) {
        LinearLayout row = Widgets.row(c);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        for (int i = 0; i < actions.size(); i++) {
            Actions.Action a = actions.get(i);
            Button b = new Button(c, p, icon(a), label(c, a, card));
            b.setOnClickListener(x -> l.act(a, card));
            row.addView(b, i == 0 ? new LinearLayout.LayoutParams(Widgets.WRAP, Ui.px(c, StoreStyle.BUTTON_H))
                    : Widgets.after(c, Widgets.WRAP, Ui.px(c, StoreStyle.BUTTON_H), StoreStyle.BUTTON_GAP));
        }
        return row;
    }

    static int icon(Actions.Action a) {
        switch (a) {
            case INSTALL: return R.drawable.lumen_ic_install;
            case UPDATE: case UPDATE_CORE: return R.drawable.lumen_ic_upgrade;
            case RESTART: return R.drawable.lumen_ic_refresh;
            case OPEN: return R.drawable.lumen_ic_picture_mode;
            case PIN_QUICK: return R.drawable.lumen_ic_pin;
            case PIN_KEY: return R.drawable.lumen_ic_remote;
            case REMOVE: return R.drawable.lumen_ic_delete;
            default: return R.drawable.lumen_ic_arrow_back;
        }
    }

    static String label(Context c, Actions.Action a, Shelf.Card card) {
        boolean again = card.state == Shelf.State.FAILED;
        switch (a) {
            case INSTALL: return c.getString(again ? R.string.store_action_retry : R.string.store_action_install);
            case UPDATE: return again ? c.getString(R.string.store_action_retry)
                    : c.getString(R.string.store_state_update, card.item.offer.build.versionName);
            case UPDATE_CORE: return c.getString(R.string.store_action_update_core);
            case RESTART: return c.getString(R.string.lumen_restart_now);
            case OPEN: return c.getString(R.string.store_action_open);
            case PIN_QUICK: return c.getString(R.string.store_pin_quick);
            case PIN_KEY: return c.getString(R.string.store_pin_keys);
            case REMOVE: return c.getString(R.string.store_action_remove);
            default: return c.getString(R.string.lumen_back);
        }
    }

    /** The install steps: title and "step N of M", the bar, the steps with their marks (or why it failed). */
    private static LinearLayout progress(Context c, Palette p, Shelf.Card card, Steps.Step step, boolean menuRow) {
        LinearLayout col = Widgets.column(c);
        LinearLayout head = Widgets.row(c);
        head.setGravity(Gravity.BOTTOM);
        TextView title = StoreStyle.text(c, StoreStyle.PROGRESS, card.state == Shelf.State.FAILED ? p.error : p.text1);
        // a failure says where it stopped ("The file did not pass the Lumen signature check."), else the running state
        title.setText(card.state == Shelf.State.FAILED ? why(c, card.item.why) : Looks.state(c, card));
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        head.addView(title, new LinearLayout.LayoutParams(0, Widgets.WRAP, 1f));
        if (step != null && card.state != Shelf.State.FAILED) {
            TextView n = StoreStyle.text(c, StoreStyle.TAB, p.text2);
            n.setText(c.getString(R.string.store_step_of, Steps.number(step), Steps.count(menuRow)));
            head.addView(n, Widgets.after(c, Widgets.WRAP, Widgets.WRAP, StoreStyle.STATE_GAP));
        }
        col.addView(head, new LinearLayout.LayoutParams(Widgets.MATCH, Widgets.WRAP));
        col.addView(new Bar(c, p, card.state == Shelf.State.REMOVING ? Steps.INSTALLING : Steps.progress(card.item)),
                Widgets.below(c, Widgets.MATCH, Ui.px(c, StoreStyle.BAR_H), StoreStyle.BAR_GAP));
        if (card.state == Shelf.State.REMOVING) return col;
        LinearLayout row = Widgets.row(c);
        boolean failed = card.state == Shelf.State.FAILED;
        Catalog.Build b = card.item.offer.build;
        for (Steps.Step s : Steps.of(menuRow)) {
            Steps.Mark mk = Steps.mark(s, step, failed);
            int color = mk == Steps.Mark.DONE ? p.ok : mk == Steps.Mark.NOW ? p.text1 : mk == Steps.Mark.FAILED ? p.error : p.text3;
            int icon = mk == Steps.Mark.DONE ? R.drawable.lumen_ic_check_circle : mk == Steps.Mark.NOW ? R.drawable.lumen_ic_progress
                    : mk == Steps.Mark.FAILED ? R.drawable.lumen_ic_error : R.drawable.lumen_ic_pending;
            int text = mk == Steps.Mark.DONE ? stepDone(s) : stepName(s);
            String t = s == Steps.Step.DOWNLOAD && mk == Steps.Mark.DONE && b != null
                    ? c.getString(R.string.store_step_downloaded, Looks.size(c, b.size)) : c.getString(text);
            row.addView(Widgets.line(c, icon, mk == Steps.Mark.DONE ? p.ok : color, StoreStyle.STATE_ICON, t, StoreStyle.STEP,
                    mk == Steps.Mark.DONE ? p.text2 : color, StoreStyle.STATE_GAP),
                    s.ordinal() == 0 ? new LinearLayout.LayoutParams(Widgets.WRAP, Widgets.WRAP)
                            : Widgets.after(c, Widgets.WRAP, Widgets.WRAP, StoreStyle.STEPS_GAP));
        }
        col.addView(row, Widgets.below(c, Widgets.MATCH, Widgets.WRAP, StoreStyle.STEPS_TOP));
        return col;
    }

    static int stepName(Steps.Step s) {
        switch (s) {
            case DOWNLOAD: return R.string.store_step_download;
            case CHECK: return R.string.store_step_check;
            case INSTALL: return R.string.store_step_install;
            default: return R.string.store_step_row;
        }
    }

    static int stepDone(Steps.Step s) {
        return s == Steps.Step.CHECK ? R.string.store_step_checked : stepName(s);
    }

    static String why(Context c, StoreView.Op.Why w) {
        switch (w) {
            case DOWNLOAD: return c.getString(R.string.store_offline_none);
            case CHECK: return c.getString(R.string.store_why_check);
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

    private static LinearLayout where(Context c, Palette p, Shelf.Card card, ModulePackage mp, String lang, boolean coreRows) {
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

    private static LinearLayout facts(Context c, Palette p, Shelf.Card card, String lang, boolean steps, ModulePackage mp,
            boolean menuRow) {
        LinearLayout col = Widgets.column(c);
        Catalog.Build b = card.item.offer.build;
        List<String> news = b == null ? java.util.Collections.emptyList() : b.changes(lang);
        if (steps) {
            col.addView(section(c, p, c.getString(R.string.store_sec_next)));
            ModuleRows.Row r = mp.row();
            String page = Looks.page(c, r == null ? null : r.section, card.module().category);
            List<String> next = new java.util.ArrayList<>();
            if (menuRow) next.add(c.getString(R.string.store_next_row, page));      // an app has no row to name
            next.add(c.getString(R.string.store_next_updates));
            next.add(c.getString(R.string.store_next_remove));
            bullets(c, p, col, next);
        } else if (!news.isEmpty() && card.state != Shelf.State.NEEDS_OS) {
            col.addView(section(c, p, c.getString(R.string.store_sec_new, b.versionName)));
            bullets(c, p, col, news);
        }
        boolean top = col.getChildCount() == 0;
        col.addView(section(c, p, c.getString(R.string.store_sec_facts)),
                Widgets.below(c, Widgets.MATCH, Widgets.WRAP, top ? 0 : StoreStyle.COL_GAP / 2));
        LinearLayout table = Widgets.column(c);
        if (b != null && !b.minOs.isEmpty()) fact(c, p, table, R.string.store_fact_needs, c.getString(R.string.store_fact_needs_value, b.minOs), 0);
        if (b != null && !steps) fact(c, p, table, R.string.store_fact_size, Looks.size(c, b.size), 0);
        fact(c, p, table, R.string.store_fact_author, card.module().developer, 0);
        if (b != null) fact(c, p, table, R.string.store_fact_signature, c.getString(R.string.store_fact_signed),
                R.drawable.lumen_ic_verified);
        // the file's sha256 before its Install or Update button (2026-12-15: version, what is new and the hash)
        if (b != null && !steps) fact(c, p, table, R.string.store_fact_sha256, Access.confirmLine(b), 0, 3);
        col.addView(table, Widgets.below(c, Widgets.MATCH, Widgets.WRAP, StoreStyle.SECTION_GAP));
        Access.Kept kept = card.item.offer.kept;
        if (kept != Access.Kept.NONE && !card.item.offer.removable) {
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

    /** A button of the page: icon and label in a pill; focused the focus fill, larger and lifted. */
    static final class Button extends LinearLayout {
        private final Palette pal;
        private final GradientDrawable fill;
        private final android.widget.ImageView icon;
        private final TextView text;

        Button(Context c, Palette p, int ic, String label) {
            super(c);
            pal = p;
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            int pad = Ui.px(c, StoreStyle.BUTTON_PAD);
            setPaddingRelative(pad, 0, pad, 0);
            fill = StoreStyle.round(c, p.surface2, Theme.Radius.PILL);
            setBackground(fill);
            setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View v, Outline o) {
                    o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), v.getHeight() / 2f);
                }
            });
            Widgets.shadow(this, p);
            setFocusable(true);
            setClickable(true);
            setDefaultFocusHighlightEnabled(false);
            int is = Ui.px(c, StoreStyle.BUTTON_ICON);
            icon = Widgets.icon(c, ic, p.text1);
            addView(icon, new LayoutParams(is, is));
            text = StoreStyle.text(c, StoreStyle.BUTTON, p.text1);
            text.setText(label);
            text.setSingleLine(true);
            addView(text, Widgets.after(c, Widgets.WRAP, Widgets.WRAP, StoreStyle.BUTTON_ICON_GAP));
            setContentDescription(label);
            paint(false);
        }

        @Override
        protected void onFocusChanged(boolean focused, int direction, android.graphics.Rect previous) {
            super.onFocusChanged(focused, direction, previous);
            paint(focused);
            float s = focused ? StoreStyle.BUTTON_FOCUS : 1f;
            boolean still = Ui.reducedMotion(getContext());
            animate().scaleX(s).scaleY(s).setDuration(still ? 0 : focused ? Theme.Motion.FOCUS_IN : Theme.Motion.FOCUS_OUT)
                    .setInterpolator(Curves.STANDARD).start();
        }

        private void paint(boolean focused) {
            fill.setColor(focused ? pal.focus : pal.surface2);
            int ink = focused ? pal.onFocus : pal.text1;
            icon.setColorFilter(ink);
            text.setTextColor(ink);
            setElevation(Ui.px(getContext(), focused ? StoreStyle.CARD_ELEVATION_FOCUSED : StoreStyle.CARD_ELEVATION));
        }
    }

    /** The install bar: the track and the part done. */
    private static final class Bar extends View {
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final Palette pal;
        private final float done;

        Bar(Context c, Palette p, float done) {
            super(c);
            this.pal = p;
            this.done = done;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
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
