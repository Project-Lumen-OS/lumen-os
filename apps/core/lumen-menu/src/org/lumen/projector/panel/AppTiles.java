// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;

import org.lumen.menu.MenuState;
import org.lumen.menu.quick.ItemKind;
import org.lumen.menu.quick.QuickCatalog;
import org.lumen.menu.quick.QuickItem;
import org.lumen.projector.R;
import org.lumen.remote.keys.KeyApp;
import org.lumen.remote.keys.KeyApps;
import org.lumen.system.HelperApps;
import org.lumen.ui.Newest;
import org.lumen.ui.theme.Ui;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Each installed app that can be opened, with its own name and icon: OK opens it as a key of the remote does ({@link KeyApps}, the child lock is
 * asked first). Android is asked for the apps of the user's menu when the card opens, and for all of them only while the editor lists them.
 */
final class AppTiles implements QuickSource {
    private static final String PREFIX = QuickCatalog.APP;
    /** The side of the picture that is kept of an icon, design px: the largest one drawn is a little smaller. */
    private static final int PICTURE = 56;
    private static final ExecutorService BG = Executors.newSingleThreadExecutor(r -> new Thread(r, "lumen-app-tiles"));
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** By the id of the tile what was read last, for the next menu: its first picture has the tiles then. */
    private static Map<String, App> known = Map.of();

    /** {@code updated}: when it was installed or updated last, its icon is the same until then. */
    private record App(String pkg, String name, long updated, TileIcon icon) {}

    private final MenuController menu;
    private final Card card;
    private final Newest reads = new Newest();
    /** What the tiles of this menu are made of. Another menu may have read since. */
    private Map<String, App> apps = known;

    AppTiles(MenuController menu, Card card) {
        this.menu = menu;
        this.card = card;
    }

    @Override public List<QuickItem> items() {
        return apps.entrySet().stream().map(e -> QuickItem.of(e.getKey(), ItemKind.SHORTCUT, QuickCatalog.APPS, e.getValue().pkg)).toList();
    }

    @Override public CharSequence title(String id) { return apps.get(id).name; }

    @Override public TileIcon icon(String id) { return apps.get(id).icon; }

    @Override public Face now(String id, MenuState st) { return Face.PLAIN; }

    @Override public void press(String id) {
        if (!menu.setupDone(id)) return;
        String pkg = apps.get(id).pkg;
        menu.closeThen(() -> { if (!KeyApps.launch(menu.app, pkg)) menu.host.toast(R.string.lumen_qe_unavailable); });
    }

    // ================================================================== asking Android

    @Override public void look(Set<String> ids, boolean every) {
        List<String> pkgs = ids.stream().filter(id -> id.startsWith(PREFIX)).map(id -> id.substring(PREFIX.length())).toList();
        if (!every) {                                          // the icons of the whole list go with the editor
            apps = new LinkedHashMap<>(apps);
            apps.keySet().retainAll(ids);
            known = apps;
            if (pkgs.isEmpty()) {
                reads.drop();
                return;
            }
        }
        Map<String, App> before = apps;
        Consumer<Map<String, App>> answer = reads.only(this::heard);
        BG.execute(() -> {
            Map<String, App> now = new LinkedHashMap<>();
            if (every) for (KeyApp a : KeyApps.launchable(menu.app)) { if (!HelperApps.PACKAGES.contains(a.pkg)) read(menu.app, a.pkg, a.label, before, now); }
            else for (String pkg : pkgs) if (KeyApps.installed(menu.app, pkg)) read(menu.app, pkg, KeyApps.label(menu.app, pkg), before, now);
            MAIN.post(() -> answer.accept(now));
        });
    }

    private void heard(Map<String, App> now) {
        boolean others = !now.equals(apps);
        apps = known = now;
        if (others) card.replaced();
    }

    private static void read(Context c, String pkg, String name, Map<String, App> before, Map<String, App> now) {
        long updated;
        try {
            updated = c.getPackageManager().getPackageInfo(pkg, 0).lastUpdateTime;
        } catch (PackageManager.NameNotFoundException e) {     // it went in between
            return;
        }
        App had = before.get(PREFIX + pkg);
        now.put(PREFIX + pkg, new App(pkg, name, updated, had != null && had.updated == updated ? had.icon : icon(c, pkg)));
    }

    /** Drawn once here: an icon of several layers with its mask is too much for every frame. */
    private static TileIcon icon(Context c, String pkg) {
        Drawable d = KeyApps.icon(c, pkg);
        if (d == null) return TileIcon.of(R.drawable.lumen_ic_tiles);
        int side = Ui.px(c, PICTURE);
        Bitmap b = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
        d.setBounds(0, 0, side, side);
        d.draw(new Canvas(b));
        return TileIcon.coloured(() -> new BitmapDrawable(c.getResources(), b));
    }
}
