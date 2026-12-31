// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.data;

import android.content.Context;

import org.lumen.home.App;
import org.lumen.home.Prefs;
import org.lumen.home.model.AppOrder;
import org.lumen.home.model.AppPick;
import org.lumen.home.model.HomeLayout;
import org.lumen.parental.Parental;
import org.lumen.parental.ParentalRules;
import org.lumen.parental.ParentalState;
import org.lumen.system.HelperApps;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The apps that Home offers now, in the order of the user: what is installed, without the apps that he has hidden and, in child mode, without those that
 * the parent has not picked. The start page, the page of all apps and the search have them from here. Worker threads.
 */
public final class AppList {
    /** Apps that Home shows first until the user has an order of his own. */
    private static final List<String> FIRST = Arrays.asList(AppSource.PKG_YOUTUBE, AppSource.PKG_KINOPOISK, AppSource.PKG_PLAY);

    /** Everything that can be started, also what child mode keeps back. */
    final List<AppSource.Entry> installed;
    /** The names of the apps that are not kept back, by package. */
    final Map<String, String> labels = new HashMap<>();
    /** What Home shows, and what the user has hidden. */
    public final List<Card> shown = new ArrayList<>();
    final List<Card> hidden = new ArrayList<>();

    private AppList(List<AppSource.Entry> installed) { this.installed = installed; }

    public static AppList load(Context c, App app) {
        AppSource.Apps found = AppSource.load(c);
        migrateKeys(app.prefs(), found.resolved);
        AppList out = new AppList(found.entries);
        ParentalState lock = Parental.load(c);
        Map<String, AppSource.Entry> byPkg = new HashMap<>();
        List<AppOrder.App> all = new ArrayList<>();
        for (AppSource.Entry a : found.entries) {
            String pkg = a.cn.getPackageName();
            if (!ParentalRules.visible(lock, pkg)) continue;
            byPkg.put(pkg, a);
            all.add(new AppOrder.App(pkg, a.label));
            out.labels.put(pkg, a.label);
        }
        HomeLayout lay = app.layout().get();
        Locale loc = Locale.getDefault();
        for (AppOrder.App a : AppOrder.order(all, lay.order, lay.hidden, lay.shown, HelperApps.PACKAGES, FIRST, loc)) out.shown.add(card(byPkg.get(a.pkg)));
        for (AppOrder.App a : AppOrder.hiddenOnes(all, lay.hidden, lay.shown, HelperApps.PACKAGES, loc)) out.hidden.add(card(byPkg.get(a.pkg)));
        return out;
    }

    private static Card card(AppSource.Entry a) {
        Card k = new Card(Card.APP, a.cn.getPackageName(), a.label);
        k.pkg = a.cn.getPackageName();
        k.appLabel = a.label;
        k.system = a.system;
        k.image = AppSource.imageKey(a);
        k.intent = a.cn.flattenToString();
        k.color = TvpSource.placeholder(k.pkg);
        return k;
    }

    /** Order and hidden apps stored by component (Home before one app per package) move to packages, once. */
    private static void migrateKeys(Prefs p, List<AppPick.Activity> resolved) {
        List<String> order = p.list(Prefs.K_FAVORITES);
        Set<String> hidden = p.set(Prefs.K_HIDDEN_APPS), shown = p.set(HomeLoader.K_UNHIDDEN_APPS);
        if (AppPick.oldKeys(order)) p.putList(Prefs.K_FAVORITES, AppPick.order(order));
        if (AppPick.oldKeys(hidden)) p.putSet(Prefs.K_HIDDEN_APPS, AppPick.hidden(hidden, resolved));
        if (AppPick.oldKeys(shown)) p.putSet(HomeLoader.K_UNHIDDEN_APPS, AppPick.shown(shown));
    }
}
