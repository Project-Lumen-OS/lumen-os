// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.screen;

import android.util.Log;

import org.lumen.home.App;
import org.lumen.home.data.Card;
import org.lumen.home.data.HomeData;
import org.lumen.home.model.FocusMap;
import org.lumen.home.model.HomeLayout;
import org.lumen.home.model.LayoutPlan;
import org.lumen.home.model.RowKind;

import java.util.ArrayList;
import java.util.List;

/**
 * An app or a folder that is being moved with the arrows: through the grid on the Apps page, on the dock one place sideways
 * or one row up or down. Each step is stored. The top level keeps its new order (folders too); in a folder the folder
 * keeps its order.
 */
public final class AppMove {
    private final App mApp;
    private final HomeContent mContent;
    private final FocusMap mMap;
    private final Rows mRows;
    private final AppsPage mApps;
    private int mAt = -1;

    public AppMove(App app, HomeContent content, FocusMap map, Rows rows, AppsPage apps) {
        mApp = app;
        mContent = content;
        mMap = map;
        mRows = rows;
        mApps = apps;
    }

    /** Where the moved one is now, -1 when nothing is moved. */
    public int at() {
        return mAt;
    }

    public boolean on() {
        return mAt >= 0;
    }

    /** The item at {@code index} of the page that is shown is picked up. */
    public void start(int index) {
        mAt = index;
        mark();
    }

    private boolean grid() {
        return mMap.page == FocusMap.H_APPS;
    }

    private void mark() {
        if (grid()) mApps.markMoving(mAt);
        else mRows.markMoving(mAt);
    }

    /** One arrow (a direction of {@link FocusMap}); true when the item went to another place. */
    public boolean step(int dir) {
        HomeData d = mContent.data();
        List<Card> list = grid() ? mApps.cards() : d.dock;
        int to = target(dir);
        if (to < 0 || to >= list.size() || to == mAt) return false;
        list.add(to, list.remove(mAt));
        mAt = to;
        store(d, list);
        mContent.rebuild();
        if (grid()) mApps.focus(to);
        else mRows.focusDock(mMap, to);
        mark();
        return true;
    }

    private int target(int dir) {
        if (grid()) return mApps.next(mAt, dir);
        if (dir == FocusMap.LEFT) return mAt - 1;
        if (dir == FocusMap.RIGHT) return mAt + 1;
        // up and down only where the dock has more than one row
        return mRows.count(RowKind.APPS) < 2 ? mAt : mAt + (dir == FocusMap.DOWN ? LayoutPlan.PER_LINE : -LayoutPlan.PER_LINE);
    }

    private void store(HomeData d, List<Card> list) {
        HomeLayout l = mApp.layout().get();
        if (grid() && mApps.folder() != null) {
            HomeLayout.Folder f = l.folder(mApps.folder());
            Card card = d.folder(mApps.folder());
            if (f != null && card != null) {
                ArrayList<String> order = new ArrayList<>();
                for (Card k : list) order.add(k.pkg);
                card.members = String.join("\n", order);
                for (String pkg : f.apps) if (!order.contains(pkg)) order.add(pkg);      // those that are not installed now
                f.apps.clear();
                f.apps.addAll(order);
            }
        } else {
            if (grid()) {
                d.dock.clear();
                d.dock.addAll(list);
            }
            l.keepOrder(d.dockTokens());
        }
        if (!mApp.layout().put(l)) Log.w(App.TAG, "order not stored");
    }

    /** The item stays where it is; {@code reload}: what was held back meanwhile is loaded. */
    public void end(boolean reload) {
        if (!on()) return;
        mAt = -1;
        mApps.endMoving();
        mRows.endMoving();
        if (reload) mContent.loadSoon(false);
    }
}
