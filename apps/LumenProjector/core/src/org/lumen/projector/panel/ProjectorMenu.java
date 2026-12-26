// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.util.Log;

import org.lumen.menu.FeatureStore;
import org.lumen.menu.MenuProfile;
import org.lumen.projector.Family;
import org.lumen.projector.Ui;
import org.lumen.projector.home.HomeScreens;
import org.lumen.projector.host.MenuParts;

import java.util.Locale;

/**
 * The owner of the shared projector menu on every projector (apps/core/lumen-menu): one MenuController over
 * what the family puts into it ({@link MenuParts}: the projector under it, its own pages, its windows), built on first use and
 * again after a change of the language. A family with little memory lets it go with its last window. The values live beside it in
 * the one store of the process ({@link #store}), which needs no menu. The game menu, a module that only some models have
 * (apps/core/lumen-gamemenu), lives in the same windows. Main thread only.
 *
 * <p>Whoever opens the menu comes through {@link QuickPanel}, but for a held gear ({@link #gearLong}).
 */
public final class ProjectorMenu {
    private static final String TAG = "ProjectorMenu";
    private static final MenuParts PARTS = Family.menu();
    private static FeatureStore sStore;
    private static MenuController sMenu;
    /** The store and the language that {@link #sMenu} was built with. */
    private static FeatureStore sShown;
    private static Locale sLocale;
    private static MenuRemote sRemote;
    private static FeatureStore sRemoteOf;

    private ProjectorMenu() {}

    /**
     * The values of the projector and the one way to change them, without any view: for keys, the serial port, the game menu,
     * Lumen Core. For the life of the process, or until the projector offers other things ({@link MenuParts#current}).
     */
    public static FeatureStore store(Context c) {
        if (sStore == null || !PARTS.current(sStore.device())) {
            sStore = AppStore.of(c, PARTS.features(c.getApplicationContext()), new HomeScreens(c));
        }
        return sStore;
    }

    /**
     * Values of the projector have moved without a write of their rows ({@link FeatureStore#stale}): the vendor changed them by itself, or
     * Lumen did it for another reason. What was read before counts for nobody any more, and a menu on the screen shows the new ones. Any thread.
     */
    public static void moved() {
        Ui.main().post(() -> {
            if (sStore != null) sStore.stale();
        });
    }

    /** The menu, built on first use (texts follow the locale it was built in). */
    public static MenuController get(Context c) {
        Context app = c.getApplicationContext();
        Locale now = app.getResources().getConfiguration().getLocales().get(0);
        FeatureStore values = store(app);
        if (sMenu != null && (!now.equals(sLocale) || values != sShown)) drop();
        if (sMenu == null) {
            sMenu = new MenuController(app, values, PARTS.pages(app, values.device()), PARTS.windows(app));
            if (!PARTS.kept()) sMenu.setOwner(LIGHT);
            sLocale = now;
            sShown = values;
        }
        return sMenu;
    }

    /** The projector for Lumen Core: the store without a view. The menu is built only for a page of its own that is asked for. */
    public static org.lumen.control.Projector remote(Context c) {
        Context app = c.getApplicationContext();
        FeatureStore values = store(app);
        if (sRemote == null || values != sRemoteOf) {
            sRemote = new MenuRemote(app, values, f -> get(app).openPageOf(f));
            sRemoteOf = values;
        }
        return sRemote;
    }

    /** The menu if it is built now, else null (no build just to refresh). */
    public static MenuController built() { return sMenu; }

    private static void drop() {
        MenuController m = sMenu;
        sMenu = null;
        if (m != null) m.dispose();
    }

    /** Little memory: the menu goes with its last window. The way back from a screen that it opened keeps it, and it is the menu again then. */
    private static final MenuController.Owner LIGHT = new MenuController.Owner() {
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

    /** The vendor's events settle before the input on screen takes its picture copies (the stock signal card's wait). */
    static final long INPUTS_SETTLE_MS = 1_500;
    /** Several events of one change are one read. */
    static final long REREAD_MS = 300;
    private static final Runnable OUTDATED = () -> {
        if (sStore != null) sStore.outdated();
    };
    private static final Runnable REREAD = () -> {
        if (sStore != null) sStore.stale();
    };
    private static Context sInputsApp;
    private static final Runnable INPUTS_CHECK = () -> {
        Context c = sInputsApp;
        if (c == null || !InputPictures.stored(c)) return;             // nothing stored: stock, nothing is read
        try {
            store(c).moved();
        } catch (Throwable t) {
            Log.w(TAG, "picture values of every input: " + t);
        }
    };

    /** App start: the vendor's events ({@link #onTvEvent}) let the input on screen take its picture copies. */
    public static void installInputs(Context c) { sInputsApp = c.getApplicationContext(); }

    /**
     * A TV event of the vendor HAL (any thread, it only posts): a stable new signal (type 0 "status:3", after an input or
     * format change), a picture mode (5), an HDR type (13) or a colour event (16): the values read before it count no more, for a
     * remote key and for Lumen Core too, an open menu shows the new ones, and
     * after a signal or a mode, 1.5 s later, the input on screen takes the picture values a copy left for it (lumen-menu
     * InputPictures), only when one is stored.
     */
    public static void onTvEvent(int type, String msg) {
        if (sInputsApp == null) return;
        boolean stable = type == 0 && msg != null && msg.trim().startsWith("status:3");
        if (!stable && type != 5 && type != 13 && type != 16) return;
        Ui.main().post(OUTDATED);
        Ui.main().removeCallbacks(REREAD);
        Ui.main().postDelayed(REREAD, REREAD_MS);
        if (!stable && type != 5) return;
        Ui.main().removeCallbacks(INPUTS_CHECK);
        Ui.main().postDelayed(INPUTS_CHECK, INPUTS_SETTLE_MS);
    }

    /** The language changed (App): the shown menu closes, the next use builds it again with the new texts. */
    public static void onLocaleChanged() { drop(); }

    /**
     * Process start: the rows of the professional settings page become "Remote buttons" actions that this menu answers
     * (lumen-menu ProKeys; the menu is built when the list or a key first needs it).
     */
    public static void installKeys(Context c) {
        ProKeys.install(c, ProjectorMenu::get);
    }

    /** The gear is held (KeyReceiver): the long action of the profile, else {@code fallback}, for which no menu is built. */
    public static void gearLong(Context c, Runnable fallback) {
        if (sMenu == null) {
            MenuProfile p = MenuController.profile(c.getApplicationContext());
            if (!p.ok() || "none".equals(p.gearLong())) {
                fallback.run();
                return;
            }
        }
        try {
            get(c).onGearLong(fallback);
        } catch (Throwable t) {
            Log.e(TAG, "gear long press", t);
            fallback.run();
        }
    }
}
