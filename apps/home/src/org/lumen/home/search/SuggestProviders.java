// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.search;

import android.app.SearchManager;
import android.app.SearchableInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.SystemClock;
import android.util.Log;

import org.lumen.home.App;
import org.lumen.home.R;
import org.lumen.home.data.Card;
import org.lumen.home.data.TvpSource;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Content search through installed apps' suggestion providers: every searchable that takes
 * part in global search (Kinopoisk, Spotify today), queried in parallel with a 1.5 s budget each.
 * Needs GLOBAL_SEARCH (privileged). Results carry the provider's intent, validated by IntentGuard on
 * launch.
 */
public final class SuggestProviders {
    private SuggestProviders() {}

    private static final long BUDGET_MS = 1500;
    private static final int LIMIT = 10;
    private static final ExecutorService POOL = Executors.newFixedThreadPool(3, r -> {
        Thread t = new Thread(r, "lumen-home-suggest");
        t.setDaemon(true);
        return t;
    });


    public static List<Card> query(Context c, String q) {
        return query(c, q, null);
    }

    /** The results of the apps that publish them, only of {@code onlyPkg} when it is not null. */
    public static List<Card> query(Context c, String q, String onlyPkg) {
        ArrayList<Card> out = new ArrayList<>();
        if (q == null || q.trim().length() < 2) return out;
        List<SearchableInfo> list;
        SearchManager sm = c.getSystemService(SearchManager.class);
        try {
            list = sm.getSearchablesInGlobalSearch();
        } catch (Throwable t) {
            Log.w(App.TAG, "searchables: " + t);
            return out;
        }
        if (list == null) return out;
        ArrayList<Future<List<Card>>> fs = new ArrayList<>();
        for (SearchableInfo si : list) {
            if (si == null || si.getSuggestAuthority() == null) continue;
            ComponentName act = si.getSearchActivity();
            if (act == null || c.getPackageName().equals(act.getPackageName())) continue;
            if (onlyPkg != null && !onlyPkg.equals(act.getPackageName())) continue;
            fs.add(POOL.submit(() -> one(c, sm, si, q)));
        }
        long deadline = SystemClock.uptimeMillis() + BUDGET_MS;
        for (Future<List<Card>> f : fs) {
            try {
                long left = Math.max(1, deadline - SystemClock.uptimeMillis());
                out.addAll(f.get(left, TimeUnit.MILLISECONDS));
            } catch (Throwable t) {
                f.cancel(true);
            }
        }
        return out;
    }

    private static List<Card> one(Context c, SearchManager sm, SearchableInfo si, String q) {
        List<Card> out = new ArrayList<>();
        long t0 = SystemClock.uptimeMillis();
        String pkg = si.getSearchActivity().getPackageName();
        String label = pkg;
        try {
            label = c.getPackageManager().getApplicationLabel(c.getPackageManager().getApplicationInfo(pkg, 0)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            // gone meanwhile: its package name stays
        }
        try (Cursor cu = sm.getSuggestions(si, q, LIMIT)) {
            if (cu == null) return out;
            while (cu.moveToNext() && out.size() < LIMIT) {
                String title = text(cu, SearchManager.SUGGEST_COLUMN_TEXT_1);
                if (title == null || title.isEmpty()) continue;
                Card k = new Card(Card.PROGRAM, "sg:" + pkg + ":" + out.size(), title);
                k.pkg = pkg;
                k.appLabel = label;
                k.meta = meta(c, cu, label);
                k.image = image(cu);
                k.aspect = Card.A_16_9;
                k.intent = intent(cu, si).setPackage(pkg).putExtra(SearchManager.QUERY, q).toUri(Intent.URI_INTENT_SCHEME);
                k.color = TvpSource.placeholder(title + pkg);
                out.add(k);
            }
            Log.i(App.TAG, "suggest auth=" + si.getSuggestAuthority() + " n=" + out.size() + " ms=" + (SystemClock.uptimeMillis() - t0));
        } catch (Throwable t) {
            Log.w(App.TAG, "suggest " + si.getSuggestAuthority() + ": " + t);
        }
        return out;
    }

    /** Null when the app does not give the column. */
    private static String text(Cursor cu, String column) {
        int i = cu.getColumnIndex(column);
        return i < 0 ? null : cu.getString(i);
    }

    private static long number(Cursor cu, String column) {
        int i = cu.getColumnIndex(column);
        return i < 0 || cu.isNull(i) ? 0 : cu.getLong(i);
    }

    /** The app, the year and the length; without the two the second line of the app itself. */
    private static String meta(Context c, Cursor cu, String label) {
        List<String> meta = new ArrayList<>(List.of(label));
        long year = number(cu, SearchManager.SUGGEST_COLUMN_PRODUCTION_YEAR), ms = number(cu, SearchManager.SUGGEST_COLUMN_DURATION);
        if (year > 0) meta.add(String.valueOf(year));
        if (ms > 0) {
            int min = (int) Math.max(1, Math.round(ms / 60_000.0));
            meta.add(min >= 60 ? c.getString(R.string.dur_h_min, min / 60, min % 60) : c.getString(R.string.dur_min, min));
        }
        String second = text(cu, SearchManager.SUGGEST_COLUMN_TEXT_2);
        if (meta.size() == 1 && second != null) meta.add(second);
        return String.join(" · ", meta);
    }

    /** The picture of the result, else its icon if that is an address; null for none. */
    private static String image(Cursor cu) {
        String card = text(cu, SearchManager.SUGGEST_COLUMN_RESULT_CARD_IMAGE), icon = text(cu, SearchManager.SUGGEST_COLUMN_ICON_1);
        if (card != null && !card.isEmpty()) return card;
        return icon != null && icon.matches("(?s)(http|content:|android\\.resource:).*") ? icon : null;
    }

    /** What opens the result: its own action and data, else those that the app names for all of them. */
    private static Intent intent(Cursor cu, SearchableInfo si) {
        String action = text(cu, SearchManager.SUGGEST_COLUMN_INTENT_ACTION), data = text(cu, SearchManager.SUGGEST_COLUMN_INTENT_DATA);
        String id = text(cu, SearchManager.SUGGEST_COLUMN_INTENT_DATA_ID);
        if (action == null) action = si.getSuggestIntentAction();
        if (data == null) data = si.getSuggestIntentData();
        if (data != null && id != null) data += "/" + Uri.encode(id);
        return new Intent(action != null ? action : Intent.ACTION_SEARCH, data != null ? Uri.parse(data) : null);
    }
}
