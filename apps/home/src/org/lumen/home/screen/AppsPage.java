// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.screen;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.lumen.home.R;
import org.lumen.home.data.Card;
import org.lumen.home.data.HomeData;
import org.lumen.home.model.FocusMap;
import org.lumen.home.model.HomeLayout;
import org.lumen.home.model.Vitrina;
import org.lumen.home.ui.Theme;
import org.lumen.home.ui.TileView;
import org.lumen.ui.Grid;
import org.lumen.ui.theme.Theme.Focus;
import org.lumen.ui.theme.Theme.Space;
import org.lumen.ui.theme.Theme.Stroke;
import org.lumen.ui.theme.Theme.Text;

import java.util.ArrayList;
import java.util.List;

/**
 * The page All apps: the top level (apps and folders) or the apps of an open folder as dock tiles, 6 per line, over the
 * veiled art. It knows which folder is open, where it was opened from and which tile has the focus.
 */
public final class AppsPage {
    private static final int COLS = 6;

    private final Context mContext;
    private final Tiles mTiles;
    private final Runnable mClick;
    private final FrameLayout mPage, mGrid;
    private final TextView mTitle, mHint;
    private final ArrayList<TileView> mShown = new ArrayList<>();
    private final ArrayList<Card> mCards = new ArrayList<>();
    private int mIndex;
    /** The open folder, null for the whole top level. */
    private String mFolder;
    private boolean mFromHome;

    /** {@code click}: a mouse on a tile, which has the focus then. */
    public AppsPage(Context c, Tiles tiles, Runnable click) {
        mContext = c;
        mTiles = tiles;
        mClick = click;
        mPage = new FrameLayout(c);
        mPage.setClipChildren(false);
        mPage.setVisibility(View.GONE);
        mGrid = new FrameLayout(c);
        mGrid.setClipChildren(false);
        mGrid.setClipToPadding(false);
        mPage.addView(mGrid, Place.all());
        // the title and its hint stand on the grid: the column ends a text gap above the first row and grows upward
        // (a long folder name, a larger system text size), never into the tiles
        LinearLayout head = new LinearLayout(c);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setGravity(Gravity.BOTTOM | Gravity.START);
        mTitle = new TextView(c);
        mTitle.setText(R.string.tab_apps);
        head.addView(mTitle);
        // the held OK is taught on the page itself, every time it shows (a hidden gesture is never only remembered)
        mHint = new TextView(c);
        mHint.setText(R.string.apps_hint);
        head.addView(mHint);
        // it stands on the first line as that line looks focused: lifted, grown and ringed (Vitrina.liftRoom)
        int liftRoom = Vitrina.liftRoom(Grid.DOCK_H, Focus.LIFT, Space.OFFSET_HOME, Stroke.FOCUS_RING_GAP, Stroke.FOCUS_RING);
        mGrid.addView(head, Place.at(-2, Theme.px(Grid.APPS_GRID_Y - Space.TEXT_GAP - liftRoom), Grid.MARGIN, 0));
        styleHead();
    }

    public View view() {
        return mPage;
    }

    // ------------------------------------------------------------------ what it shows

    /** The page comes up on its first tile, or goes. */
    public void show(boolean on, boolean animate) {
        mPage.setVisibility(on ? View.VISIBLE : View.GONE);
        if (!on) return;
        mIndex = 0;
        if (animate && Theme.animations()) {
            mPage.setAlpha(0f);
            mPage.animate().alpha(1f).setDuration(Theme.PAGE_SCROLL_MS).start();
        }
    }

    /** The tiles of {@code d}, null for none yet; a folder that is gone gives way to the whole page. */
    public void bind(HomeData d) {
        for (TileView t : mShown) mGrid.removeView(t);
        mShown.clear();
        mCards.clear();
        if (d == null) return;
        Card open = mFolder == null ? null : d.folder(mFolder);
        if (open == null) mFolder = null;
        mCards.addAll(open != null ? d.members(open) : d.dock);
        mTitle.setText(open != null ? open.title : mContext.getString(R.string.tab_apps));
        for (int i = 0; i < mCards.size(); i++) {
            final int at = i;
            TileView t = mTiles.app(mCards.get(i), d);
            t.setOnClickListener(v -> {
                mIndex = at;
                mClick.run();
            });
            mGrid.addView(t, Place.at(Theme.px(Grid.DOCK_W), Theme.px(Grid.DOCK_H), Vitrina.gridX(i, COLS), Vitrina.gridY(i, COLS)));
            mShown.add(t);
        }
        mIndex = Math.max(0, Math.min(mIndex, mShown.size() - 1));
    }

    // ------------------------------------------------------------------ the folder

    /** The id of the open folder, null for the whole top level. */
    public String folder() {
        return mFolder;
    }

    /** {@link #bind} shows the apps of this folder from now on; {@code fromHome}: it was opened on the dock, and BACK returns there. */
    public void enter(String id, boolean fromHome) {
        mFolder = id;
        mFromHome = fromHome;
    }

    /** The whole top level from now on. The answer: whether BACK leads to the dock. */
    public boolean leave() {
        mFolder = null;
        return mFromHome;
    }

    // ------------------------------------------------------------------ the focus

    /** The place of the focused tile. */
    public int index() {
        return mIndex;
    }

    public void focus(int i) {
        mIndex = i;
    }

    /** The focus on the tile of this card; it stays where it is when the page has none. */
    public void focus(String id) {
        for (int i = 0; i < mCards.size(); i++) if (id.equals(mCards.get(i).id)) mIndex = i;
    }

    /** The card with the focus, null on an empty page. */
    public Card card() {
        return mIndex < mCards.size() ? mCards.get(mIndex) : null;
    }

    /** The cards in their order; moving an app changes it. */
    List<Card> cards() {
        return mCards;
    }

    /** Where a direction of {@link FocusMap} leads from the tile at {@code from}, -1 out of the grid. */
    int next(int from, int dir) {
        return FocusMap.grid(from, mCards.size(), COLS, dir);
    }

    /** One arrow; true when the focus went to another tile. */
    public boolean move(int dir) {
        int n = mShown.isEmpty() ? -1 : next(mIndex, dir);
        if (n < 0 || n == mIndex) return false;
        mIndex = n;
        return true;
    }

    // ------------------------------------------------------------------ painting

    public void paint(FocusMap map, boolean animate) {
        for (int i = 0; i < mShown.size(); i++) mShown.get(i).setFocusedState(map.gridFocused(i, mIndex), animate);
        if (map.page != FocusMap.H_APPS) return;
        float y = -Theme.pxf(Vitrina.gridOffset(mIndex, mShown.size(), COLS));
        mGrid.animate().translationY(y).setDuration(animate && Theme.animations() ? Theme.PAGE_SCROLL_MS : 0)
                .setInterpolator(Theme.EMPHASIZED).start();
    }

    /** The tile at {@code i} is the one that is moved: it wears the arrows. */
    void markMoving(int i) {
        if (i < mShown.size()) mShown.get(i).setMoving(true);
    }

    void endMoving() {
        for (TileView t : mShown) t.setMoving(false);
    }

    public void restyle() {
        styleHead();
        for (TileView t : mShown) t.restyle();
    }

    private void styleHead() {
        Theme.text(mTitle, Text.HEADLINE, Theme.TEXT1);
        Theme.text(mHint, Text.CAPTION, Theme.TEXT2);
    }

    /** A card as test/ui names it: app:PKG or folder:ID. */
    public static String name(Card k) {
        return k.kind == Card.FOLDER ? k.id : "app:" + k.pkg;
    }
}
