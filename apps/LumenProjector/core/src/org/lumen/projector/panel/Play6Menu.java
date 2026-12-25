// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.util.Log;
import android.view.View;

import org.lumen.menu.FeatureStore;
import org.lumen.menu.MenuProfile;
import org.lumen.projector.Device;
import org.lumen.projector.Ui;
import org.lumen.projector.ui.OverlayHost;
import org.lumen.projector.ui.Panel;

import java.util.Locale;
import java.util.function.Consumer;

/**
 * Play 6 (dragon_healthy): the owner of the shared projector menu (apps/core/lumen-menu, the design notes sections
 * 8 and 10). One MenuController (quick panel D) with the Play 6 adapter (Play6Features) and pages (Play6MenuPages); no
 * game menu (the stock Play 6 has none: menu.json game_menu off, gear long = the fallback, Android TV settings).
 *
 * Low memory: the controller is built when the
 * menu opens and dropped as soon as no menu window of it is left on screen (the root view of its window left the
 * window manager), unless a device screen or an Android page opened from the menu will come back to it on BACK
 * ({@link #holdFor}, MenuController.setScreenHold). The menu is also built again when the language (the old one
 * closed first, R7) or the eye protection presence (NUI reader) changed. Main thread only.
 */
public final class Play6Menu {
    private static final String TAG = "LumenMenu";
    private static FeatureStore sStore;
    /** The store the menu below was built on. */
    private static FeatureStore sShown;
    private static MenuController sMenu;
    private static Locale sLocale;
    private static boolean sEye;
    /** A device screen opened from the menu is up and comes back to it on BACK: keep the controller. */
    private static boolean sHeld;

    private Play6Menu() {}

    /** The values of the projector and the one way to change them, without any view (ProjectorMenu.store on the other models). */
    public static FeatureStore store(Context c) {
        boolean eye = Device.hasEyeProtection();
        if (sStore == null || eye != sEye) {
            Context app = c.getApplicationContext();
            sStore = AppStore.of(app, new Play6Features(app, eye));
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
            sMenu.close();
            sMenu = null;
        }
        if (sMenu == null) {
            sMenu = new MenuController(app, store.device(), new Play6MenuPages(app));
            sMenu.setScreenHold(back -> holdFor(app, back));         // an Android page opened from the menu, BACK
            sLocale = now;
            sShown = store;
        }
        return sMenu;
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
        sHeld = false;
        what.accept(get(c));
        watch(c.getApplicationContext());
    }

    /**
     * BACK of a device screen opened from the menu (Play6Features.open): the controller is kept while the screen is
     * up; {@code back} (the module's way back to the row that opened it) runs on the same controller.
     */
    static Runnable holdFor(Context c, Runnable back) {
        final Context app = c.getApplicationContext();
        sHeld = true;
        final MenuController m = sMenu;
        return () -> {
            sHeld = false;
            if (m != null && sMenu == null) sMenu = m;               // released meanwhile: the same one comes back
            if (back != null) back.run();
            watch(app);
        };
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

    /** After a show: drop the controller once its window is gone and no other menu window of ours is up. */
    private static void watch(Context app) {
        Panel p = OverlayHost.get(app).current();
        View root = p instanceof QpdPanel ? p.rootView() : null;
        if (root == null) {
            Ui.main().post(() -> releaseIfClosed(app));
            return;
        }
        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) {}

            @Override public void onViewDetachedFromWindow(View v) {
                v.removeOnAttachStateChangeListener(this);
                Ui.main().post(() -> releaseIfClosed(app));
            }
        });
    }

    private static void releaseIfClosed(Context app) {
        if (sMenu == null || sHeld) return;
        Panel p = OverlayHost.get(app).current();
        if (p instanceof QpdPanel && p.isShowing()) return;             // a newer menu window of the same controller
        Log.i(TAG, "menu window closed: controller released");
        sMenu = null;
    }
}
