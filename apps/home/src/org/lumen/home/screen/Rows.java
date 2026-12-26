// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.screen;

import android.content.Context;
import android.widget.FrameLayout;

import org.lumen.home.R;
import org.lumen.home.data.Card;
import org.lumen.home.data.HomeData;
import org.lumen.home.data.PortChip;
import org.lumen.home.model.FocusMap;
import org.lumen.home.model.LayoutPlan;
import org.lumen.home.model.RowKind;
import org.lumen.home.model.Vitrina;
import org.lumen.home.ui.RowView;
import org.lumen.home.ui.Theme;
import org.lumen.home.ui.TileView;
import org.lumen.ui.Grid;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * What stands under the hero, from the top: the cards of Continue watching when there are three or more, the dock with
 * one to three rows of apps and folders, and the bottom line with the input chips and the round buttons. It builds the
 * tiles of a {@link LayoutPlan}, says what each one stands for, and paints the focus that {@link FocusMap} has.
 */
public final class Rows {
    /** A mouse or a finger on a tile; {@code held}: a long click. */
    public interface Touch {
        void on(int row, int item, boolean held);
    }

    /** One row as it is on screen. */
    private static final class Row {
        final RowKind kind;
        /** The strip that slides, null for the bottom line. */
        final RowView strip;
        /** Which item of the dock its first tile is (rows of apps can be several). */
        final int start;
        /** Its cards; on the bottom line those of the chips, null for the chip that lists all sources. */
        List<Card> cards;

        Row(RowKind kind, RowView strip, List<Card> cards, int start) {
            this.kind = kind;
            this.strip = strip;
            this.cards = cards;
            this.start = start;
        }
    }

    private static final String[] ROUND_NAMES = { "apps", "layout", "settings" };

    private final Context mContext;
    private final Tiles mTiles;
    private final FrameLayout mPage;
    private final Touch mTouch;
    private final ArrayList<Row> mRows = new ArrayList<>();
    /** The bottom line: input chips, then the round buttons. */
    private final ArrayList<TileView> mBottom = new ArrayList<>();
    private int mChips;

    public Rows(Context c, Tiles tiles, FrameLayout page, Touch touch) {
        mContext = c;
        mTiles = tiles;
        mPage = page;
        mTouch = touch;
    }

    // ------------------------------------------------------------------ building

    /** New tiles for {@code d}, placed by {@code plan}. The answer is their geometry for the {@link FocusMap}. */
    public FocusMap.Row[] build(HomeData d, LayoutPlan plan) {
        mPage.removeAllViews();
        mRows.clear();
        mBottom.clear();
        ArrayList<FocusMap.Row> out = new ArrayList<>();
        for (RowKind k : d.plan.rows) {
            switch (k) {
                case CONTINUE:
                    out.add(strip(k, d.cont, plan.upnextY, 0, d));
                    break;
                case APPS:
                    // one strip per row of the layout; a copy of each part, so a move in the dock never breaks the shown rows
                    for (int r = 0; r < plan.dockY.length; r++) {
                        int st = plan.rowStart[r];
                        out.add(strip(k, new ArrayList<>(d.dock.subList(st, st + plan.rowCount[r])), plan.dockY[r], st, d));
                    }
                    break;
                default:
                    out.add(bottomLine(d));
            }
        }
        return out.toArray(new FocusMap.Row[0]);
    }

    /** A sliding row (Continue cards or a row of the dock) at design y. */
    private FocusMap.Row strip(RowKind kind, List<Card> cards, int y, int start, HomeData d) {
        RowView rv = new RowView(mContext);
        rv.setTitle(null, null);
        rv.setHideBefore(true);
        ArrayList<TileView> tiles = new ArrayList<>();
        for (Card k : cards) tiles.add(kind == RowKind.CONTINUE ? mTiles.begun(k) : mTiles.app(k, d));
        rv.setTiles(tiles);
        touch(tiles, mRows.size());
        mPage.addView(rv, Place.at(-1, -2, Grid.MARGIN, y));
        mRows.add(new Row(kind, rv, cards, start));
        return rv.geometry();
    }

    private void touch(List<TileView> tiles, int row) {
        for (int i = 0; i < tiles.size(); i++) {
            final int item = i;
            tiles.get(i).setOnClickListener(v -> mTouch.on(row, item, false));
            tiles.get(i).setOnLongClickListener(v -> {
                mTouch.on(row, item, true);
                return true;
            });
        }
    }

    /**
     * The bottom line: up to 3 input chips, 4 with three HDMI ports (with more inputs the last one opens the source menu), then the round
     * buttons All apps, Customize Home and Settings on the right margin.
     */
    private FocusMap.Row bottomLine(HomeData d) {
        final int row = mRows.size();
        int n = d.inputs.size(), ports = d.ports();
        mChips = Vitrina.chips(n, ports);
        ArrayList<Card> cards = new ArrayList<>();
        for (int i = 0; i < mChips; i++) {
            boolean more = Vitrina.moreChip(n, ports) && i == mChips - 1;
            Card k = more ? null : d.inputs.get(i);
            cards.add(k);
            add(chip(k), Vitrina.chipX(i, mChips), Vitrina.chipW(mChips), Grid.CHIP_H);
        }
        int[] icons = { org.lumen.icons.R.drawable.lumen_ic_apps, org.lumen.icons.R.drawable.lumen_ic_layout,
                org.lumen.icons.R.drawable.lumen_ic_settings };
        int[] names = { R.string.tab_apps, R.string.customize_home, R.string.settings_button };
        for (int i = 0; i < Vitrina.ROUNDS; i++) {
            TileView t = new TileView(mContext, TileView.ROUND);
            t.setTitle(mContext.getString(names[i]), null);
            t.setIcon(mContext.getDrawable(icons[i]).mutate());
            add(t, Vitrina.roundX(i), Grid.ROUND, Grid.ROUND);
        }
        for (int i = 0; i < mBottom.size(); i++) {
            final int item = i;
            mBottom.get(i).setOnClickListener(v -> mTouch.on(row, item, false));
        }
        mRows.add(new Row(RowKind.INPUTS, null, cards, 0));
        return new FocusMap.Row(Vitrina.bottomCenters(n, ports));
    }

    private void add(TileView t, int x, int w, int h) {
        mPage.addView(t, Place.at(Theme.px(w), Theme.px(h), x, Grid.CHIPS_Y));
        mBottom.add(t);
    }

    /** An input with the lines and the grey of its one port state (HomeLoader: PortChip.lines); null: all sources. */
    private TileView chip(Card k) {
        TileView t = new TileView(mContext, TileView.CHIP, Vitrina.chipW(mChips));
        if (k == null) {
            t.setTitle(mContext.getString(R.string.source_title), null);
            t.setIcon(mContext.getDrawable(org.lumen.icons.R.drawable.lumen_ic_input).mutate());
            return t;
        }
        t.setTitle(k.title, k.meta);
        // a console is what the HDMI app calls one (lumen-hdmiports GameDevice), whatever name the user gave the input
        int icon = k.icon == R.drawable.ic_gamepad ? org.lumen.icons.R.drawable.lumen_ic_gamepad
                : k.icon == 0 || k.icon == R.drawable.ic_hdmi ? org.lumen.icons.R.drawable.lumen_ic_hdmi : k.icon;
        t.setIcon(mContext.getDrawable(icon).mutate());
        t.setOff(off(k));
        return t;
    }

    private static boolean off(Card k) {
        return k.kind == Card.INPUT && PortChip.off(k.state);
    }

    /**
     * The Continue card {@code id} leaves its row where it stands, {@code left} are the cards that stay, and the focus goes to
     * its neighbour. Nothing else is built anew. False when it is not in a row, or the last one there.
     */
    public boolean remove(String id, List<Card> left, FocusMap map) {
        int r = first(RowKind.CONTINUE), at = r < 0 ? -1 : indexOf(r, id);
        if (at < 0 || mRows.get(r).cards.size() < 2) return false;
        Row row = mRows.get(r);
        row.cards = left;
        ArrayList<TileView> tiles = new ArrayList<>(row.strip.tiles());
        tiles.remove(at);
        row.strip.setTiles(tiles);
        touch(tiles, r);
        map.removeItem(r, at, row.strip.geometry());
        return true;
    }

    // ------------------------------------------------------------------ what stands where

    /** The first row of this kind, -1 for none. */
    public int first(RowKind kind) {
        for (int r = 0; r < mRows.size(); r++) if (mRows.get(r).kind == kind) return r;
        return -1;
    }

    /** Rows of this kind: a dock can have several. */
    int count(RowKind kind) {
        int n = 0;
        for (Row row : mRows) if (row.kind == kind) n++;
        return n;
    }

    /** The kind of row {@code r}, null when there is none. */
    public RowKind kind(int r) {
        return r >= 0 && r < mRows.size() ? mRows.get(r).kind : null;
    }

    /** The card of an item; null for a round button, the chip of all sources, and an item that is not there. */
    public Card card(int r, int item) {
        return kind(r) != null && item < mRows.get(r).cards.size() ? mRows.get(r).cards.get(item) : null;
    }

    /** Input chips on the bottom line; the round buttons come after them. */
    public int chips() {
        return mChips;
    }

    /** The place on the top level of an item of a row of the dock. */
    public int dockIndex(int r, int item) {
        return mRows.get(r).start + item;
    }

    private int indexOf(int r, String id) {
        List<Card> l = mRows.get(r).cards;
        for (int i = 0; i < l.size(); i++) if (l.get(i) != null && id.equals(l.get(i).id)) return i;
        return -1;
    }

    /** The focus on the card {@code id} in whichever row of {@code kind} holds it now, else at the row's start; on the bottom line it keeps its place. */
    public void focus(FocusMap map, RowKind kind, String id, int item) {
        int first = first(kind);
        if (first < 0) return;
        for (int r = first; id != null && r < mRows.size(); r++) {
            int i = mRows.get(r).kind == kind ? indexOf(r, id) : -1;
            if (i >= 0) {
                map.focusItem(r, i);
                return;
            }
        }
        map.focusItem(first, kind == RowKind.INPUTS ? item : 0);
    }

    // ------------------------------------------------------------------ moving an app

    /** The row that holds item {@code i} of the top level, -1 without a dock. */
    private int dockRow(int i) {
        int out = -1;
        for (int r = 0; r < mRows.size(); r++) if (mRows.get(r).kind == RowKind.APPS && (out < 0 || i >= mRows.get(r).start)) out = r;
        return out;
    }

    /** The focus on item {@code i} of the top level. */
    void focusDock(FocusMap map, int i) {
        int r = dockRow(i);
        if (r >= 0) map.focusItem(r, i - mRows.get(r).start);
    }

    /** Item {@code i} of the top level is the one that is moved: it wears the arrows. */
    void markMoving(int i) {
        int r = dockRow(i);
        TileView t = r < 0 ? null : mRows.get(r).strip.tile(i - mRows.get(r).start);
        if (t != null) t.setMoving(true);
    }

    void endMoving() {
        for (Row row : mRows) if (row.strip != null) for (TileView t : row.strip.tiles()) t.setMoving(false);
    }

    // ------------------------------------------------------------------ painting

    /** Exactly one tile shows the focus, whatever came before; the strips slide with it while Home's page is shown. */
    public void paint(FocusMap map, boolean animate) {
        for (int r = 0; r < mRows.size(); r++) {
            RowView strip = mRows.get(r).strip;
            List<TileView> tiles = strip == null ? mBottom : strip.tiles();
            for (int i = 0; i < tiles.size(); i++) tiles.get(i).setFocusedState(map.itemFocused(r, i), animate);
            if (strip != null && map.page == FocusMap.H_HOME) strip.scrollTo(map.first(r), animate);
        }
    }

    public void restyle() {
        for (Row row : mRows) if (row.strip != null) row.strip.restyle();
        for (TileView t : mBottom) t.restyle();
    }

    // ------------------------------------------------------------------ for the dump of Home

    /** The focused item: round:apps|layout|settings, app:PKG, folder:ID, chip:N, continue:N. */
    public String name(int r, int i) {
        RowKind k = kind(r);
        if (k == null) return "-";
        if (k == RowKind.INPUTS) return i < mChips ? "chip:" + i : "round:" + (i - mChips < ROUND_NAMES.length ? ROUND_NAMES[i - mChips] : "?");
        if (k == RowKind.APPS) return card(r, i) == null ? "app:-" : AppsPage.name(card(r, i));
        return k.name().toLowerCase(Locale.ROOT) + ":" + i;
    }

    /** The cards of the Continue watching row in their order, by their ids. */
    public String begun() {
        int r = first(RowKind.CONTINUE);
        StringBuilder b = new StringBuilder();
        if (r >= 0) for (Card k : mRows.get(r).cards) b.append(b.length() == 0 ? "" : ",").append(k == null ? "-" : k.id);
        return "ids=" + b;
    }

    /** The input chips, "title|line|on" or "...|off" (greyed), "more" for the source menu chip. */
    public String inputs() {
        int r = first(RowKind.INPUTS);
        StringBuilder b = new StringBuilder();
        if (r >= 0) {
            for (Card k : mRows.get(r).cards) {
                b.append(b.length() == 0 ? "" : ";");
                if (k == null) b.append("more");
                else b.append(k.title).append('|').append(k.meta).append('|').append(off(k) ? "off" : "on");
            }
        }
        return "n=" + (r < 0 ? 0 : mRows.get(r).cards.size()) + " " + b;
    }
}
