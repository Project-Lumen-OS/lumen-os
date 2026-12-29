// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.store;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.lumen.ui.Palette;
import org.lumen.ui.theme.Curves;
import org.lumen.ui.theme.Theme;
import org.lumen.ui.theme.Ui;

/**
 * The Store's main screen, option A "Витрина": the header (Store mark, name, the unit and its Lumen OS), the category
 * tabs, the grid of cards (three by three on screen, more rows scroll by whole rows) and the passport of the focused
 * card. The arrows move as ShelfFocus says (mirrored in a right to left language); OK opens the module's page.
 * It is shown again with everything that the Engine tells of, up to twice a second while a file is on its way: cards and
 * tabs that stay keep their views, for a new one in the place of the one in the focus begins small and grows into it again.
 */
final class ShowcaseView extends FrameLayout {
    interface Listener {
        void open(Card card);
    }

    private final Palette pal;
    private final String lang;
    private final Listener listener;
    private final LinearLayout tabsRow;
    private final FrameLayout grid;
    private final PassportView passport;
    private final PassportView.Extras extras;
    private final TextView source;
    private final TextView device;
    private final TextView note;
    private final List<TabView> tabViews = new ArrayList<>();
    private final List<CardView> cardViews = new ArrayList<>();

    private Shelf shelf;
    private Shelf.Tab tab;
    private int tabIndex, cardIndex = -1, top;
    private String focusPkg;
    private boolean onTabs;

    ShowcaseView(Context c, Palette p, String lang, PassportView.Extras extras, Listener listener) {
        super(c);
        this.pal = p;
        this.lang = lang;
        this.extras = extras;
        this.listener = listener;
        setBackground(field(c, p));
        setClipChildren(false);
        setClipToPadding(false);

        LinearLayout header = Widgets.row(c);
        ImageView mark = new ImageView(c);
        mark.setImageResource(R.drawable.store_icon);
        mark.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        int ms = Ui.px(c, StoreStyle.MARK);
        header.addView(mark, new LinearLayout.LayoutParams(ms, ms));
        TextView app = StoreStyle.text(c, StoreStyle.APP, p.text1);
        app.setText(R.string.store_title);
        app.setSingleLine(true);
        header.addView(app, Widgets.after(c, Widgets.WRAP, Widgets.WRAP, StoreStyle.HEADER_GAP));
        source = StoreStyle.text(c, StoreStyle.DEVICE, p.text2);
        source.setMaxLines(2);
        source.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams rest = Widgets.after(c, 0, Widgets.WRAP, StoreStyle.HEADER_GAP);
        rest.weight = 1f;
        header.addView(source, rest);
        device = StoreStyle.text(c, StoreStyle.DEVICE, p.text2);
        device.setSingleLine(true);
        device.setEllipsize(TextUtils.TruncateAt.END);
        header.addView(device, Widgets.after(c, Widgets.WRAP, Widgets.WRAP, StoreStyle.HEADER_GAP));
        place(this, header, StoreStyle.SAFE_X, StoreStyle.SAFE_Y, StoreStyle.CONTENT_W, StoreStyle.HEADER_H);

        tabsRow = Widgets.row(c);
        tabsRow.setClipChildren(false);
        tabsRow.setClipToPadding(false);
        place(this, tabsRow, StoreStyle.SAFE_X, StoreStyle.TABS_Y, StoreStyle.CONTENT_W, StoreStyle.TAB_H);

        grid = new FrameLayout(c);
        grid.setClipChildren(false);
        grid.setClipToPadding(false);
        place(this, grid, StoreStyle.SAFE_X, StoreStyle.GRID_Y, StoreStyle.GRID_W, StoreStyle.GRID_H);

        note = StoreStyle.text(c, StoreStyle.BODY, p.text2);
        note.setGravity(Gravity.CENTER);
        place(this, note, StoreStyle.SAFE_X, StoreStyle.GRID_Y, StoreStyle.GRID_W, StoreStyle.GRID_H);

        passport = new PassportView(c, p, lang);
        place(this, passport, StoreStyle.PASS_X, StoreStyle.GRID_Y, StoreStyle.PASS_W, StoreStyle.GRID_H);
    }

    /** The Sand field with its glow (the shared pages' look). */
    static GradientDrawable field(Context c, Palette p) {
        GradientDrawable d = new GradientDrawable();
        d.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        d.setColors(new int[] {p.bgGlow, p.bg});
        d.setGradientCenter(StoreStyle.GLOW_X, StoreStyle.GLOW_Y);
        d.setGradientRadius(Ui.px(c, StoreStyle.GLOW_R));
        return d;
    }

    /** {@code v} at design x / y (x from the start edge: mirrored in a right to left language), w x h. */
    static void place(FrameLayout parent, View v, int x, int y, int w, int h) {
        parent.addView(v, at(parent.getContext(), x, y, w, h));
    }

    private static LayoutParams at(Context c, int x, int y, int w, int h) {
        LayoutParams lp = new LayoutParams(Ui.px(c, w), Ui.px(c, h), Gravity.TOP | Gravity.START);
        lp.setMarginStart(Ui.px(c, x));
        lp.topMargin = Ui.px(c, y);
        return lp;
    }

    /** The unit's line of the header (its name from Core, then "Lumen OS" and the version). */
    void device(String name, String os) {
        if (os.isEmpty()) device.setText(name);
        else if (name.isEmpty()) device.setText(getContext().getString(R.string.store_os_only, os));
        else device.setText(getContext().getString(R.string.store_device, name, os));
    }

    /** Where the list comes from when it is not the server, beside the name of the Store: "" for nothing to say. */
    void source(CharSequence text) { source.setText(text); }

    /**
     * Shows {@code s}: the tab the user was on (or the first), the card that had the focus (by package) or the first;
     * {@code empty} is the line the grid shows when the tab holds no card (checking, offline, nothing yet).
     */
    void show(Shelf s, CharSequence empty) {
        shelf = s;
        tab = s.find(tab);
        tabIndex = s.tabs.indexOf(tab);
        buildTabs();
        List<Card> cards = s.cards(tab);
        int at = -1;
        for (int i = 0; i < cards.size(); i++) if (cards.get(i).pkg().equals(focusPkg)) at = i;
        cardIndex = cards.isEmpty() ? -1 : at >= 0 ? at : Math.max(0, Math.min(cardIndex, cards.size() - 1));
        buildGrid(cards);
        note.setText(cards.isEmpty() ? empty : "");
        note.setVisibility(cards.isEmpty() ? VISIBLE : GONE);
        post(this::refocus);
    }

    /** Puts the focus back where the model says (a card, or the tab when the grid is empty or the user is on the tabs). */
    void refocus() {
        if (cardViews.isEmpty() || onTabs) {
            if (tabIndex >= 0 && tabIndex < tabViews.size()) tabViews.get(tabIndex).requestFocus();
            if (cardViews.isEmpty()) passport.show(null, null, extras);
            return;
        }
        focusCard(Math.max(0, cardIndex));
    }

    /** The tabs of the shelf. The same ones as before only get their numbers. */
    private void buildTabs() {
        if (!sameTabs()) {
            tabsRow.removeAllViews();
            tabViews.clear();
            Context c = getContext();
            for (Shelf.Tab t : shelf.tabs) {
                TabView v = new TabView(c, pal, t);
                tabsRow.addView(v, tabViews.isEmpty() ? new LinearLayout.LayoutParams(Widgets.WRAP, Widgets.MATCH)
                        : Widgets.after(c, Widgets.WRAP, Widgets.MATCH, StoreStyle.TAB_GAP));
                tabViews.add(v);
            }
        }
        for (int i = 0; i < tabViews.size(); i++) tabViews.get(i).show(shelf.tabs.get(i).count, i == tabIndex);
    }

    private boolean sameTabs() {
        if (tabViews.size() != shelf.tabs.size()) return false;
        for (int i = 0; i < tabViews.size(); i++) if (!tabViews.get(i).tab.same(shelf.tabs.get(i))) return false;
        return true;
    }

    /** {@code cards} in their places. A package that is there already keeps its view, and with it the focus. */
    private void buildGrid(List<Card> cards) {
        Map<String, CardView> had = new HashMap<>();
        for (CardView v : cardViews) had.put(v.card.pkg(), v);
        cardViews.clear();
        Context c = getContext();
        int gap = StoreStyle.GRID_GAP;
        int cw = (StoreStyle.GRID_W - gap * (ShelfFocus.COLS - 1)) / ShelfFocus.COLS;
        int ch = (StoreStyle.GRID_H - gap * (ShelfFocus.ROWS - 1)) / ShelfFocus.ROWS;
        for (int i = 0; i < cards.size(); i++) {
            CardView kept = had.remove(cards.get(i).pkg()), v = kept != null ? kept : new CardView(c, pal, lang);
            v.show(cards.get(i));
            LayoutParams lp = at(c, i % ShelfFocus.COLS * (cw + gap), ShelfFocus.row(i) * (ch + gap), cw, ch);
            if (kept != null) {
                v.setLayoutParams(lp);
            } else {
                v.setOnClickListener(x -> listener.open(v.card));
                grid.addView(v, lp);
            }
            cardViews.add(v);
        }
        for (CardView gone : had.values()) grid.removeView(gone);
        top = ShelfFocus.top(Math.max(0, cardIndex), top, cards.size());
        scroll();
    }

    /** Shows the rows top .. top + ROWS - 1 (the others hidden, so they take no focus and draw nothing). */
    private void scroll() {
        int gap = StoreStyle.GRID_GAP;
        int ch = (StoreStyle.GRID_H - gap * (ShelfFocus.ROWS - 1)) / ShelfFocus.ROWS;
        float dy = -Ui.pxf(getContext(), top * (ch + gap));
        for (int i = 0; i < cardViews.size(); i++) {
            CardView v = cardViews.get(i);
            int r = ShelfFocus.row(i);
            v.setTranslationY(dy);
            v.setVisibility(r >= top && r < top + ShelfFocus.ROWS ? VISIBLE : INVISIBLE);
        }
    }

    private void focusCard(int i) {
        if (i < 0 || i >= cardViews.size()) return;
        cardIndex = i;
        onTabs = false;
        int t = ShelfFocus.top(i, top, cardViews.size());
        if (t != top) {
            top = t;
            scroll();
        }
        CardView v = cardViews.get(i);
        focusPkg = v.card.pkg();
        v.requestFocus();
        passport.show(v.card, ModulePackage.of(getContext(), v.card), extras);
    }

    private void selectTab(int i) {
        if (i == tabIndex || i < 0 || i >= shelf.tabs.size()) return;
        tabIndex = i;
        tab = shelf.tabs.get(i);
        for (int k = 0; k < tabViews.size(); k++) tabViews.get(k).show(shelf.tabs.get(k).count, k == i);
        cardIndex = 0;
        top = 0;
        focusPkg = null;
        List<Card> cards = shelf.cards(tab);
        buildGrid(cards);
        if (!cards.isEmpty()) passport.show(cards.get(0), ModulePackage.of(getContext(), cards.get(0)), extras);
        tabViews.get(i).requestFocus();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (shelf == null || e.getAction() != KeyEvent.ACTION_DOWN) return super.dispatchKeyEvent(e);
        ShelfFocus.Dir d = dir(e.getKeyCode(), getLayoutDirection() == LAYOUT_DIRECTION_RTL);
        if (d == null) return super.dispatchKeyEvent(e);
        boolean tabs = findFocus() == null || tabViews.contains(findFocus());
        if (tabs) {
            onTabs = true;
            if (d == ShelfFocus.Dir.DOWN) {
                if (!cardViews.isEmpty()) focusCard(ShelfFocus.enter(cardIndex, cardViews.size()));
            } else if (d != ShelfFocus.Dir.UP) {
                selectTab(ShelfFocus.tab(tabIndex, tabViews.size(), d));
            }
            return true;
        }
        int to = ShelfFocus.move(cardIndex, cardViews.size(), d);
        if (to == ShelfFocus.TABS) {
            onTabs = true;
            tabViews.get(tabIndex).requestFocus();
        } else {
            focusCard(to);
        }
        return true;
    }

    /** The logical direction of an arrow key (LEFT is the end in a right to left language), null for other keys. */
    static ShelfFocus.Dir dir(int key, boolean rtl) {
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_LEFT: return rtl ? ShelfFocus.Dir.END : ShelfFocus.Dir.START;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return rtl ? ShelfFocus.Dir.START : ShelfFocus.Dir.END;
            case KeyEvent.KEYCODE_DPAD_UP: return ShelfFocus.Dir.UP;
            case KeyEvent.KEYCODE_DPAD_DOWN: return ShelfFocus.Dir.DOWN;
            default: return null;
        }
    }

    /** One tab: its label and count (the Updates tab: a badge), filled when selected, the focus fill when focused. */
    static final class TabView extends LinearLayout {
        final Shelf.Tab tab;
        private final Palette pal;
        private final TextView label;
        private final TextView count;
        private final boolean badge;
        private final GradientDrawable fill;
        private boolean selected;

        TabView(Context c, Palette p, Shelf.Tab t) {
            super(c);
            this.tab = t;
            this.pal = p;
            this.badge = t.kind == Shelf.Tab.Kind.UPDATES;
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            int pad = Ui.px(c, StoreStyle.TAB_PAD);
            setPaddingRelative(pad, 0, pad, 0);
            fill = StoreStyle.round(c, 0, Theme.Radius.PILL);
            setBackground(fill);
            setFocusable(true);
            setDefaultFocusHighlightEnabled(false);
            label = StoreStyle.text(c, StoreStyle.TAB, p.text2);
            label.setText(Looks.tab(c, t));
            label.setSingleLine(true);
            addView(label);
            count = StoreStyle.text(c, badge ? StoreStyle.BADGE_TEXT : StoreStyle.TAB, p.text3);
            count.setSingleLine(true);
            count.setGravity(Gravity.CENTER);
            if (badge) {
                int bp = Ui.px(c, StoreStyle.BADGE_PAD);
                count.setPaddingRelative(bp, 0, bp, 0);
                count.setMinWidth(Ui.px(c, StoreStyle.BADGE));
                count.setBackground(StoreStyle.round(c, p.accentOnBg, Theme.Radius.PILL));
                addView(count, Widgets.after(c, Widgets.WRAP, Ui.px(c, StoreStyle.BADGE), StoreStyle.TAB_GAP));
            } else {
                addView(count, Widgets.after(c, Widgets.WRAP, Widgets.WRAP, StoreStyle.TAB_GAP));
            }
        }

        /** The number of its cards, and whether the grid shows them. */
        void show(int n, boolean on) {
            count.setText(String.valueOf(n));
            setContentDescription(getContext().getString(R.string.store_a11y_tab, label.getText(), n));
            selected = on;
            paint();
        }

        @Override
        protected void onFocusChanged(boolean focused, int direction, android.graphics.Rect previous) {
            super.onFocusChanged(focused, direction, previous);
            paint();
            float s = focused ? Theme.Focus.BUTTON : 1f;
            boolean still = Ui.reducedMotion(getContext());
            animate().scaleX(s).scaleY(s).setDuration(still ? 0 : focused ? Theme.Motion.FOCUS_IN : Theme.Motion.FOCUS_OUT)
                    .setInterpolator(Curves.STANDARD).start();
        }

        private void paint() {
            boolean f = isFocused();
            fill.setColor(f ? pal.focus : selected ? pal.surface2 : 0);
            int ink = f ? pal.onFocus : selected ? pal.text1 : pal.text2;
            label.setTextColor(ink);
            label.setTypeface(Ui.font(getContext(), selected || f ? StoreStyle.TAB_ON : StoreStyle.TAB));
            if (badge) count.setTextColor(Theme.Color.WHITE);
            else count.setTextColor(f ? Palette.alpha(pal.onFocus, Theme.Alpha.MUTED) : pal.text3);
            setElevation(selected && !f ? Ui.px(getContext(), StoreStyle.CARD_ELEVATION) : 0);
            Widgets.shadow(this, pal);
        }
    }
}
