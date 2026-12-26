// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.search;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;

import org.lumen.home.Launch;
import org.lumen.home.watch.WatchApps;
import org.lumen.home.watch.WatchLaunch;
import org.lumen.home.watch.WatchPick;
import org.lumen.parental.Parental;

import java.util.ArrayList;
import java.util.List;

/** One "Искать в" tile: the app, its real icon (never tinted), and whether the query goes along. */
final class SearchIn {
    final String pkg, label;
    final Drawable icon;
    final boolean searches;

    private SearchIn(String pkg, String label, Drawable icon, boolean searches) {
        this.pkg = pkg;
        this.label = label;
        this.icon = icon;
        this.searches = searches;
    }

    /**
     * "Искать в": the installed apps of the watch table (catalogue apps, Lampa first, then official services, then video
     * platforms, {@link WatchPick#searchOrder}), then the other TV apps that declare search (Play Store, Spotify). An app
     * without a search intent still gets a tile: it opens, the query stays here.
     */
    static List<SearchIn> all(Context c) {
        PackageManager pm = c.getPackageManager();
        ArrayList<String> others = new ArrayList<>();
        for (ResolveInfo ri : pm.queryIntentActivities(new Intent(Intent.ACTION_SEARCH), 0)) {
            if (ri.activityInfo == null || !ri.activityInfo.exported) continue;
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(c.getPackageName()) || others.contains(pkg)) continue;
            if (pm.getLeanbackLaunchIntentForPackage(pkg) == null) continue;
            others.add(pkg);
        }
        WatchApps table = WatchLaunch.table(c);
        ArrayList<SearchIn> out = new ArrayList<>();
        for (String pkg : WatchPick.searchOrder(table, WatchLaunch.device(c), others)) {
            if (!Parental.visible(c, pkg)) continue;          // child mode shows it nowhere
            String label = pkg;
            Drawable icon = null;
            try {
                label = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
                icon = pm.getApplicationIcon(pkg);
            } catch (PackageManager.NameNotFoundException e) {
                // gone meanwhile: its package name stays, without an icon
            }
            WatchApps.Row r = table.of(pkg);
            if (r != null) label = r.name;
            boolean launchable = pm.getLeanbackLaunchIntentForPackage(pkg) != null || pm.getLaunchIntentForPackage(pkg) != null;
            boolean searches = WatchLaunch.searchIn(c, pkg, "x") != null;
            if (searches || launchable) out.add(new SearchIn(pkg, label, icon, searches));
        }
        return out;
    }

    /** The app over {@code from}, with the words where it takes them. */
    void open(Activity from, String q) {
        Intent i = WatchLaunch.searchIn(from, pkg, q);
        if (i != null) Launch.app(from, pkg, i, "search-in " + pkg);
        else Launch.openApp(from, pkg);
    }
}
