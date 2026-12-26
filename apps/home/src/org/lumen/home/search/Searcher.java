// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.search;

import android.app.Activity;
import android.content.Context;

import org.lumen.home.App;
import org.lumen.home.Safe;
import org.lumen.home.data.AppList;
import org.lumen.home.model.Card;

import java.util.ArrayList;
import java.util.List;

/**
 * Looks for the words of the user on Home's worker: the installed apps at once, then what other apps offer for them. Only the newest words are
 * looked for and told. The list of the apps is read once for each time that the search is on screen: meanwhile one may come or go, or child
 * mode begin.
 */
final class Searcher {
    interface Found {
        /** Main thread. {@code done}: this is all; before that the apps alone. */
        void found(String words, List<Card> apps, List<Card> content, List<SearchIn> in, boolean done);
    }

    private final Activity activity;
    private final Found found;
    /** Counts what was looked for. */
    private volatile int newest;
    private volatile boolean shown;
    private volatile List<Card> installed;
    private volatile List<SearchIn> places;

    Searcher(Activity activity, Found found) {
        this.activity = activity;
        this.found = found;
    }

    void shown(boolean on) {
        shown = on;
        if (on) return;
        installed = null;
        places = null;
    }

    /** What is still under way is for nobody. */
    void cancel() { newest++; }

    void start(String words) {
        final int mine = ++newest;
        final Context c = activity.getApplicationContext();
        App.get().io().post(() -> Safe.run("search", () -> {
            if (mine != newest) return;                          // the user has typed on: the lane is for the newest words
            List<Card> all = installed;
            if (all == null) {
                all = AppList.load(c, App.get()).shown;
                if (shown) installed = all;
            }
            List<Card> apps = AppMatcher.match(all, words, null, 12);
            List<SearchIn> in = places;
            if (in == null) {
                in = SearchIn.all(c);
                if (shown) places = in;
            }
            tell(mine, words, apps, new ArrayList<>(), in, false);
            if (mine == newest) tell(mine, words, apps, SuggestProviders.query(c, words), in, true);
        }));
    }

    private void tell(int mine, String words, List<Card> apps, List<Card> content, List<SearchIn> in, boolean done) {
        activity.runOnUiThread(() -> {
            if (mine == newest) found.found(words, apps, content, in, done);
        });
    }
}
