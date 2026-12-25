// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.util.Log;

import org.lumen.menu.FeatureStore;
import org.lumen.menu.MenuProfile;
import org.lumen.projector.Device;
import org.lumen.projector.Ui;
import org.lumen.projector.home.HomeScreens;

import java.util.Locale;
import java.util.function.Consumer;

/**
 * Play 6 (dragon_healthy): the owner of the shared projector menu (apps/core/lumen-menu, the design notes sections
 * 8 and 10). One MenuController (quick panel D) with the Play 6 adapter (Play6Features) and pages (Play6MenuPages); no
 * game menu (the stock Play 6 has none: menu.json game_menu off, gear long = the fallback, Android TV settings).
 *
 * Low memory: the controller is built when the menu opens and dropped as soon as no window of it is left. The values
 * live on in the store. The menu is also built again when the language (the old one closed first, R7) or the eye protection
 * presence (NUI reader) changed. Main thread only.
 */
public final class Play6Menu {
    private static final String TAG = "LumenMenu";
    private static FeatureStore sStore;
    /** The store the menu below was built on. */
    private static FeatureStore sShown;
    private static MenuController sMenu;
    private static Locale sLocale;
    private static MenuRemote sRemote;
    private static FeatureStore sRemoteOf;
    private static boolean sEye;

    private Play6Menu() {}

    /** The values of the projector and the one way to change them, without any view (ProjectorMenu.store on the other models). */
    public static FeatureStore store(Context c) {
        boolean eye = Device.hasEyeProtection();
        if (sStore == null || eye != sEye) {
            Context app = c.getApplicationContext();
            sStore = AppStore.of(app, new Play6Features(app, eye), new HomeScreens(app));
            sEye = eye;
        }
        return sStore;
    }

    /** The menu, built on first use (texts follow the locale it was built in). */
    public static MenuController get(Context c) {
        Context app = c.getApplicationContext();
        Locale now = app.getResources().getConfiguration().getLocales().get(0);
        FeatureStore store = store(app);
        if (sMenu != null && (!now.equals(sLocale) || store != sShown)) {
            Log.i(TAG, "menu built again: " + (store != sShown ? "eye protection " + (sEye ? "available" : "gone") : "language " + now));
            drop();
        }
        if (sMenu == null) {
            sMenu = new MenuController(app, store, new Play6MenuPages(app), null);
            sMenu.setOwner(OWNER);
            sLocale = now;
            sShown = store;
        }
        return sMenu;
    }

    private static void drop() {
        MenuController m = sMenu;
        sMenu = null;
        if (m != null) m.dispose();
    }

    /** The projector for Lumen Core: the store without a view. The menu is built only for a page of its own that is asked for. */
    public static org.lumen.netapi.Projector remote(Context c) {
        Context app = c.getApplicationContext();
        FeatureStore store = store(app);
        if (sRemote == null || store != sRemoteOf) {
            sRemote = new MenuRemote(app, store, f -> get(app).openPageOf(f));
            sRemoteOf = store;
        }
        return sRemote;
    }

    /** Process start: the professional settings rows become "Remote buttons" actions of this menu (lumen-menu ProKeys). */
    public static void installKeys(Context c) {
        ProKeys.install(c, Play6Menu::get);
    }

    /** The menu built now, or null (QuickPanel.addExtension: rows reach the built menu too). */
    public static MenuController built() { return sMenu; }

    /**
     * Family.menu: {@code what} on the menu, built on first use. The controller is dropped when the window it opened is
     * gone. Main thread.
     */
    public static void use(Context c, Consumer<MenuController> what) {
        what.accept(get(c));
    }

    /**
     * Gear key held (KeyReceiver): the profile's gear long action, else {@code fallback}. The Play 6 profile says none
     * (no game menu): then only the profile is read, the menu is not built for it.
     */
    public static void gearLong(Context c, Runnable fallback) {
        try {
            MenuProfile p = MenuController.profile(c.getApplicationContext());
            if (!p.ok() || "none".equals(p.gearLong())) {
                if (fallback != null) fallback.run();
                return;
            }
            get(c).onGearLong(fallback);
        } catch (Throwable t) {
            Log.e(TAG, "gear long press", t);
            if (fallback != null) fallback.run();
        }
    }

    /** The menu goes with its last window. The way back from a screen that it opened keeps it, and it is the menu again then. */
    private static final MenuController.Owner OWNER = new MenuController.Owner() {
        @Override public void opens(MenuController m) {
            if (sMenu == m) return;
            drop();
            sMenu = m;
        }

        @Override public void idle(MenuController m) {
            Ui.main().post(() -> {
                if (sMenu != m || m.isShowing()) return;
                Log.i(TAG, "menu window closed: controller released");
                drop();
            });
        }
    };
}
