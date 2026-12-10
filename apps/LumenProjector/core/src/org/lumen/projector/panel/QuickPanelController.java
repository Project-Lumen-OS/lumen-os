// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import android.content.Context;
import android.util.Log;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuRequest;
import org.lumen.menu.MenuSpec;
import org.lumen.projector.Family;
import org.lumen.projector.KeyReceiver;
import org.lumen.projector.R;
import org.lumen.projector.Ui;

/**
 * QuickPanel's controller is the shared projector menu (apps/core/lumen-menu MenuController with the family's
 * adapter); the Z9X quick panel code of 1.0.10 lives on in the module and in the
 * adapter. This class only maps QuickPanel's calls (keys, Home tiles, SHOW_PANEL, voice, setup) onto ProjectorMenu.
 * Main thread.
 */
final class QuickPanelController {
    private static final String TAG = "LumenPanel";
    /** boolean in QuickPanel.PREFS: the Ultra 120 Hz value set last (synced from 157 on every read; ProPicture too). */
    static final String KEY_ULTRA_120 = "ultra_120";

    private final Context app;

    QuickPanelController(Context c) { app = c.getApplicationContext(); }

    void toggle() { ProjectorMenu.get(app).toggle(); }

    /** The gear's short press: the user's choice, the card or Picture settings (MenuController.onGearShort). */
    void gearShort() { ProjectorMenu.get(app).onGearShort(); }

    /** QuickPanel.SECTION_* (the v6.1 names its callers keep) onto the menu's sections and screens. */
    void show(String section) {
        if (QuickPanel.SECTION_MANUAL_KEYSTONE.equals(section)) {
            // the family's BACK: the keystone page (Z9X HB stock) or just closed (Z9X: not from the panel)
            ManualKeystonePanel.open(app, Family.KST_BACK_TO_MENU ? () -> ProjectorMenu.get(app).show(MenuSpec.KEYSTONE) : null);
            return;
        }
        if (QuickPanel.SECTION_INPUT.equals(section)) {             // the Source key's overlay, as 1.0.10
            if (KeyReceiver.isSetupComplete(app)) org.lumen.source.SourceKey.press(app, "quick_menu");
            else Ui.toast(app, R.string.toast_setup_running);
            return;
        }
        ProjectorMenu.get(app).show(sectionOf(section));
    }

    /** The menu section of a QuickPanel section name; null = the card. */
    static String sectionOf(String section) {
        if (section == null) return null;
        if (MenuRequest.byKey(section)) return MenuRequest.key(sectionOf(MenuRequest.unkey(section)));
        if (Family.HAS_3D && FeatureId.PICTURE_3D.id.equals(section)) return section;     // the 3D popup (MenuRequest.QUICK_3D)
        if (MenuRequest.keyPlace(section)) return section;     // the other key actions' places
        switch (section) {
            case QuickPanel.SECTION_PROJECTION: return MenuSpec.KEYSTONE;          // the v6.1 keystone page name
            case QuickPanel.SECTION_PROJECTION_MODE: return MenuSpec.PROJECTION;
            case QuickPanel.SECTION_GAME: return MenuSpec.GAME;                    // "hdmi"
            case QuickPanel.SECTION_FOCUS: return MenuSpec.FOCUS;
            case QuickPanel.SECTION_KEYSTONE: return MenuSpec.KEYSTONE;
            case QuickPanel.SECTION_LAMP: return MenuSpec.LAMP;
            case QuickPanel.SECTION_PICTURE: return MenuSpec.PICTURE;
            case QuickPanel.SECTION_SOUND: return MenuSpec.SOUND;
            case QuickPanel.SECTION_EYE: return MenuSpec.EYE;
            case QuickPanel.SECTION_GENERAL: return MenuSpec.GENERAL;
            default:
                Log.i(TAG, "section " + section + ": not a menu section, the card opens");
                return null;
        }
    }

    void refreshIfShowing() {
        MenuController m = ProjectorMenu.built();
        if (m != null) m.refreshIfShowing();
    }

    /** After the AF card: the menu reopens where it was, null when it is not the panel shown. */
    Runnable restorer() {
        MenuController m = ProjectorMenu.built();
        return m == null ? null : m.restorer();
    }

    /** Rows other modules add to a section page (QuickPanel.addExtension: game profile, screensaver, UI resolution). */
    static void extensionAdded(String key, QuickPanel.Extension ext) {
        String sec = sectionOf(key);
        if (sec == null) {
            Log.w(TAG, "extension for " + key + " ignored: not a menu section");
            return;
        }
        MenuController.addExtension(sec, new MenuController.Extension() {
            @Override public void addRows(Context a, org.lumen.projector.ui.Page page) { ext.addRows(a, page); }
            @Override public void onPageShown() { ext.onPageShown(); }
        }, ProjectorMenu.built());
    }


    /** Locale change: the shown menu closes; the next use builds it again with the new texts. */
    void close() {
        MenuController m = ProjectorMenu.built();
        if (m != null) m.close();
        ProjectorMenu.reset();
    }
}
