// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.util.Log;

import org.lumen.menu.FeatureStore;
import org.lumen.menu.MenuProfile;
import org.lumen.menu.ProjectorFeatures;
import org.lumen.projector.Family;
import org.lumen.projector.Ui;
import org.lumen.projector.ui.PanelHost;

import java.util.Locale;

/**
 * The owner of the shared projector menu on every projector (apps/core/lumen-menu): one
 * MenuController (quick panel D) with the family's adapter and pages (Family.menuFeatures, Family.menuPages), built
 * on first use and again after a locale change, and the game menu with the family's io when the profile and this
 * unit have it (Family.gameIo). The menu's windows live in the family's window host (Family.menuHost: null = the
 * overlay host of the menu; the MT9681 family: its activity host, never over LumenEyeGuard's cover), in the same host
 * the game menu's; a family whose menu is not rebuilt by its owner on a locale change (Family.MENU_LOCALE_REBUILD)
 * gets a new menu here on the first use in the new locale. Main thread only.
 *
 * Keys (profile keys): gear short = the user's choice, the quick menu or Picture settings (QuickPanel.gearShort,
 * MenuController.onGearShort), gear long = the profile's gear long action
 * (the game menu while game mode runs on the HDMI input on screen), else the fallback (TV settings): KeyReceiver
 * calls {@link #gearLong}.
 */
public final class ProjectorMenu {
    private static final String TAG = "ProjectorMenu";
    private static FeatureStore sStore;
    private static MenuController sMenu;
    private static Locale sLocale;

    private ProjectorMenu() {}

    /**
     * The values of the projector and the one way to change them, for the life of the process and without any view: for
     * keys, the serial port, the game menu, Lumen Core.
     */
    public static FeatureStore store(Context c) {
        if (sStore == null) sStore = AppStore.of(c, Family.menuFeatures(c.getApplicationContext()));
        return sStore;
    }

    /** The menu, built on first use (texts follow the locale it was built in). */
    public static MenuController get(Context c) {
        Context app = c.getApplicationContext();
        if (Family.MENU_LOCALE_REBUILD && sMenu != null
                && !app.getResources().getConfiguration().getLocales().get(0).equals(sLocale)) {
            sMenu.close();                                           // v3 (R7): the owner builds a new menu
            sMenu = null;
        }
        if (sMenu == null) {
            PanelHost host = Family.menuHost(app);
            ProjectorFeatures f = store(app).device();
            sMenu = host == null ? new MenuController(app, f, Family.menuPages(app, f))
                    : new MenuController(app, f, Family.menuPages(app, f), host);
            if (Family.MENU_LOCALE_REBUILD) sLocale = app.getResources().getConfiguration().getLocales().get(0);
        }
        return sMenu;
    }

    /** The menu if it was built, else null (no build just to refresh). */
    public static MenuController built() { return sMenu; }

    /** The vendor's events settle before the input on screen takes its picture copies (the stock signal card's wait). */
    static final long INPUTS_SETTLE_MS = 1_500;
    private static Context sInputsApp;
    private static final Runnable INPUTS_CHECK = () -> {
        Context c = sInputsApp;
        if (c == null || !MenuController.inputsStored(c)) return;      // nothing stored: stock, no menu built
        try {
            get(c).checkInputs();
        } catch (Throwable t) {
            Log.w(TAG, "picture values of every input: " + t);
        }
    };

    /** App start: the vendor's events ({@link #onTvEvent}) let the input on screen take its picture copies. */
    public static void installInputs(Context c) { sInputsApp = c.getApplicationContext(); }

    /**
     * A TV event of the vendor HAL (any thread, it only posts): a stable new signal (type 0 "status:3", after an input or
     * format change) or a picture mode event (5); 1.5 s later the input on screen takes the picture values a copy left
     * for it (lumen-menu InputPictures), only when one is stored.
     */
    public static void onTvEvent(int type, String msg) {
        if (sInputsApp == null) return;
        boolean stable = type == 0 && msg != null && msg.trim().startsWith("status:3");
        if (!stable && type != 5) return;
        Ui.main().removeCallbacks(INPUTS_CHECK);
        Ui.main().postDelayed(INPUTS_CHECK, INPUTS_SETTLE_MS);
    }

    /** Locale changed (App, main thread): the shown menu closes, the next use builds it again with the new texts. */
    public static void onLocaleChanged() {
        MenuController m = sMenu;
        sMenu = null;
        if (m != null) m.close();
    }

    /**
     * App.onCreate: the rows of the professional settings page become "Remote buttons" actions that this menu answers
     * (lumen-menu ProKeys; the menu is built when the list or a key first needs it).
     */
    public static void installKeys(Context c) {
        ProKeys.install(c, ProjectorMenu::get);
    }

    /** App.onCreate: the game menu watcher with the family's io, or none (no game menu in the profile or on this unit). */
    public static void installGameMenu(Context c) {
        try {
            MenuProfile p = MenuController.profile(c);
            GameMenu.Io io = p.gameMenu() && "game_menu".equals(p.gearLong()) ? Family.gameIo(c) : null;
            Log.i(TAG, "game menu " + (io != null ? "on" : "off on this unit"));
            GameMenu.install(c, io, Family.menuHost(c));
        } catch (Throwable t) {
            Log.e(TAG, "game menu install", t);
        }
    }

    /** Gear key held (KeyReceiver): the profile's gear long action, else {@code fallback}. */
    public static void gearLong(Context c, Runnable fallback) {
        try {
            get(c).onGearLong(fallback);
        } catch (Throwable t) {
            Log.e(TAG, "gear long press", t);
            if (fallback != null) fallback.run();
        }
    }
}
