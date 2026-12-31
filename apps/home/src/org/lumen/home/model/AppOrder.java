// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.model;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The order of the apps row and the Apps page. Pure. One app per package
 * ({@link AppPick}): the user's order (Prefs favorites) and hidden apps are package names; apps hidden by default
 * (org.lumen.system.HelperApps) stay hidden unless the user showed them.
 */
public final class AppOrder {
    /** One launchable app: package, label. */
    public static final class App {
        public final String pkg, label;

        public App(String pkg, String label) {
            this.pkg = pkg;
            this.label = label == null ? "" : label;
        }
    }

    private AppOrder() {}

    public static boolean hidden(App a, Set<String> hidden, Set<String> unhidden, Set<String> defaultHidden) {
        if (hidden.contains(a.pkg)) return true;
        return defaultHidden.contains(a.pkg) && !unhidden.contains(a.pkg);
    }

    /**
     * Visible apps: first the user's order (only apps still installed), then the rest: {@code firstPkgs} in their
     * order (YouTube, Kinopoisk, Play), then by label in the system language.
     */
    public static List<App> order(Collection<App> apps, List<String> userOrder, Set<String> hidden,
                                  Set<String> unhidden, Set<String> defaultHidden, List<String> firstPkgs, Locale loc) {
        ArrayList<App> visible = new ArrayList<>();
        for (App a : apps) if (!hidden(a, hidden, unhidden, defaultHidden)) visible.add(a);
        ArrayList<App> out = new ArrayList<>();
        HashSet<String> taken = new HashSet<>();
        for (String k : userOrder) {
            String pkg = AppPick.pkgOf(k);
            for (App a : visible) {
                if (a.pkg.equals(pkg) && taken.add(a.pkg)) out.add(a);
            }
        }
        ArrayList<App> rest = new ArrayList<>();
        for (App a : visible) if (!taken.contains(a.pkg)) rest.add(a);
        Collator col = Collator.getInstance(loc);
        col.setStrength(Collator.PRIMARY);
        rest.sort((x, y) -> {
            int ix = rank(firstPkgs, x.pkg), iy = rank(firstPkgs, y.pkg);
            if (ix != iy) return Integer.compare(ix, iy);
            int c = col.compare(x.label, y.label);
            return c != 0 ? c : x.pkg.compareTo(y.pkg);
        });
        out.addAll(rest);
        return out;
    }

    /** Apps the user hid (to show them again), by label. */
    public static List<App> hiddenOnes(Collection<App> apps, Set<String> hidden, Set<String> unhidden,
                                       Set<String> defaultHidden, Locale loc) {
        ArrayList<App> out = new ArrayList<>();
        for (App a : apps) if (hidden(a, hidden, unhidden, defaultHidden)) out.add(a);
        Collator col = Collator.getInstance(loc);
        out.sort((x, y) -> col.compare(x.label, y.label));
        return out;
    }

    static int rank(List<String> first, String pkg) {
        int i = first.indexOf(pkg);
        return i < 0 ? Integer.MAX_VALUE : i;
    }
}
