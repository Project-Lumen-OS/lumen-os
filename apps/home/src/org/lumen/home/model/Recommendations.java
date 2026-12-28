// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.model;

import org.lumen.home.data.Card;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * What the hero recommends: the popular films of TMDB, and whatever any installed app publishes for the start page of a television (the preview
 * programs of Android TV). The user chooses the sources in Customize Home ({@link HomeLayout#recommend}). One way for every app: none is known by its
 * name here. Pure.
 */
public final class Recommendations {
    /** Pages of the hero with one source, and with several. */
    public static final int ONE = RowPlan.MAX_HERO, SEVERAL = 8;

    private Recommendations() {}

    /** The first of each source, then the second of each, so that an app with many leaves room for the others. What two sources have stands once. */
    public static List<Card> mix(List<List<Card>> sources) {
        List<List<Card>> full = sources.stream().filter(s -> !s.isEmpty()).toList();
        int max = full.size() > 1 ? SEVERAL : ONE, longest = full.stream().mapToInt(List::size).max().orElse(0);
        List<Card> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < longest; i++) {
            for (List<Card> source : full) {
                if (out.size() < max && i < source.size() && seen.add(ContinueRules.norm(source.get(i).title))) out.add(source.get(i));
            }
        }
        return out;
    }
}
