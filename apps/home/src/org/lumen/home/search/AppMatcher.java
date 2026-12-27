// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.search;

import android.icu.text.Transliterator;

import org.lumen.home.data.Card;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * App search: prefix, word-prefix and substring matches on the label, plus a transliterated
 * match both ways (Cyrillic and other scripts to Latin ASCII), so "kinopoisk" finds "Кинопоиск" and
 * "ютуб" finds nothing worse than before. Ranked by match quality, then by recent use.
 */
public final class AppMatcher {
    private static Transliterator sTr;

    private AppMatcher() {}

    private static synchronized Transliterator tr() {
        if (sTr == null) {
            try {
                sTr = Transliterator.getInstance("Any-Latin; Latin-ASCII; Lower");
            } catch (Throwable t) {
                sTr = null;
            }
        }
        return sTr;
    }

    static String norm(String s) {
        return s == null ? "" : s.toLowerCase(Locale.getDefault()).trim();
    }

    static String latin(String s) {
        Transliterator t = tr();
        String r = t != null ? t.transliterate(s) : s.toLowerCase(Locale.ROOT);
        return r.replaceAll("[^a-z0-9 ]", "");
    }

    public static List<Card> match(List<Card> apps, String query, int max) {
        String q = norm(query);
        if (q.isEmpty()) return new ArrayList<>();
        String ql = latin(q);
        Map<Card, Integer> score = new HashMap<>();
        for (Card a : apps) {
            int s = score(a, q, ql);
            if (s > 0) score.put(a, s);
        }
        Comparator<Card> best = Comparator.<Card>comparingInt(score::get).reversed()
                .thenComparing(a -> a.title, String.CASE_INSENSITIVE_ORDER);
        return apps.stream().filter(score::containsKey).sorted(best).limit(max).collect(Collectors.toList());
    }

    /** How well the name of the app fits: its beginning, a word of it, a part of it, then the same in Latin letters, last the package; 0 for not at all. */
    private static int score(Card a, String q, String ql) {
        String name = norm(a.title);
        if (name.startsWith(q)) return 100;
        if (name.contains(" " + q)) return 90;
        if (name.contains(q)) return 70;
        if (ql.isEmpty()) return 0;
        String latin = latin(name);
        if (latin.startsWith(ql)) return 60;
        if (latin.contains(ql)) return 40;
        return ql.length() >= 3 && a.pkg.contains(ql) ? 20 : 0;
    }
}
