// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.util.Log;

import org.lumen.menu.FeatureId;
import org.lumen.projector.Family;
import org.lumen.projector.KeyReceiver;
import org.lumen.projector.R;
import org.lumen.projector.Ui;

import java.util.function.Consumer;

/**
 * The door to the projector menu for the keys (KeyReceiver), the menu requests of other apps (home.PanelRequestReceiver),
 * the voice commands and the modules of this app. The menu itself is the shared one (apps/core/lumen-menu MenuController);
 * who keeps it is the family's (Family.menu: ProjectorMenu, on the Play 6 Play6Menu, which drops it when it closes).
 * A place is the menu's own address: a section of lumen-menu MenuSpec, a row, a page, the mark of a remote key
 * (MenuRequest). Main thread, cheap, never throws.
 */
public final class QuickPanel {
    private static final String TAG = Family.TAG_PREFIX + "Panel";

    /** A place that is no page: the screen of the four corners itself (Lumen Setup, an old request). */
    public static final String MANUAL_KEYSTONE = "manual_keystone";

    /** SharedPreferences file of the panel module (org.lumen.projector process). */
    public static final String PREFS = "lumen_panel";
    /**
     * int in prefs {@link #PREFS}: the game mode last set (0 off, 1 on, 2 auto; IGmpf2 55 is not read).
     * The panel shows it on the Game tile and page; the v6.2 console profile should write it too
     * when it switches game mode, so both show one state.
     */
    public static final String KEY_GAME_MODE = "game_mode";
    /** boolean in prefs {@link #PREFS}: the Ultra 120 Hz value set last (synced from 157 on every read; ProPicture too). */
    static final String KEY_ULTRA_120 = "ultra_120";

    private QuickPanel() {}

    /** The card, or closes the menu (the voice assistant's "open the menu"). */
    public static void toggle(Context ctx) {
        menu(ctx, "toggle", MenuController::toggle);
    }

    /**
     * The gear's short press (KEYCODE_SETTINGS UP without a long press): the quick menu or Picture settings, the user's
     * choice (MenuController.onGearShort, GearKeyPrefs).
     */
    public static void gearShort(Context ctx) {
        menu(ctx, "gear short press", MenuController::onGearShort);
    }

    /** The menu at {@code place}, null = the card. The corners and the input (the Source key) are no pages of it. */
    public static void show(Context ctx, String place) {
        if (MANUAL_KEYSTONE.equals(place)) {
            safe("manual keystone", () -> Family.openManualKeystone(ctx.getApplicationContext()));
        } else if (FeatureId.INPUT.id.equals(place)) {
            safe("source", () -> source(ctx.getApplicationContext()));
        } else {
            menu(ctx, "show " + place, m -> m.show(place));
        }
    }

    private static void source(Context app) {
        if (KeyReceiver.isSetupComplete(app)) org.lumen.source.SourceKey.press(app, "quick_menu");
        else Ui.toast(app, R.string.toast_setup_running);
    }

    /** Re-reads the values of the menu on screen (no-op without one). */
    public static void refreshIfShowing() {
        safe("refresh", () -> {
            MenuController m = Family.menuBuilt();
            if (m != null) m.refreshIfShowing();
        });
    }

    /** What reopens the menu where it is now (an overlay closing over it), null when the menu is not the panel shown. */
    public static Runnable restorer() {
        try {
            MenuController m = Family.menuBuilt();
            return m == null ? null : m.restorer();
        } catch (Throwable t) {
            Log.e(TAG, "restorer failed", t);
            return null;
        }
    }

    /** Rows of another module on the page of {@code section} (MenuSpec), in the built menu and in every later one. */
    public static void addExtension(String section, MenuController.Extension rows) {
        MenuController.addExtension(section, rows, Family.menuBuilt());
    }

    private static void menu(Context ctx, String what, Consumer<MenuController> use) {
        safe(what, () -> Family.menu(ctx.getApplicationContext(), use));
    }

    private static void safe(String what, Runnable r) {
        try {
            r.run();
        } catch (Throwable t) {
            Log.e(TAG, what + " failed", t);
        }
    }
}
