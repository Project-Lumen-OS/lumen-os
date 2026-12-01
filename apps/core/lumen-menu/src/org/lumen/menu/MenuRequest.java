// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

/**
 * Requests that open a place of the menu from outside it: Lumen Home's SHOW_PANEL tiles name a section, the remote's
 * 3D key (lumen-remote key action "3d", devices/_remotes/key_actions.tsv: it sends {@link #QUICK_3D} to the projector
 * app) opens the 3D popup beside its tile, the other key actions of the stock custom keys open their place. A device's request receiver asks {@link #place} and shows that place.
 */
public final class MenuRequest {
    /**
     * The projector app's menu request (Lumen Home's tiles, an old screen's address, the menu itself after a new system
     * language): extra "section" names the place, as {@link #place}; signature permission of the projector app.
     */
    public static final String SHOW_PANEL = "org.lumen.projector.action.SHOW_PANEL";
    /** The intent action of the remote's 3D key: the small 3D window (the 3D popup on the card). */
    public static final String QUICK_3D = "org.lumen.projector.action.QUICK_3D";
    /**
     * The other stock custom-key functions (SystemUI res/_i.json, lumen-remote key actions): picture professional
     * settings (1010, newsettings image/mode_setting) = the professional settings page ({@link #PRO_PAGE}), brightness
     * (1008, brightness_bottom) = the light bar, game enhanced mode (1012, signalSource/game) = the game section, game
     * menu (1013) = the game menu.
     */
    public static final String PICTURE_PRO = "org.lumen.projector.action.PICTURE_PRO",
            BRIGHTNESS = "org.lumen.projector.action.BRIGHTNESS", GAME_MODE = "org.lumen.projector.action.GAME_MODE",
            GAME_MENU = "org.lumen.projector.action.GAME_MENU";
    /** The iris (stock custom key 1009 Aperture Adjustment, newsettings picture/iris_ring_adjustment): its row. */
    public static final String IRIS = "org.lumen.projector.action.IRIS";
    /** A place that is the whole page of the section named after it (MenuController.showPage). */
    public static final String PAGE = "page:";
    /**
     * The place of the picture's professional settings (stock image/mode_setting, the page under the picture mode: the
     * X50 family's picture.settings, the picture.pro page of Z9X, HB and Play 6), MenuController.showProPage.
     */
    public static final String PRO_PAGE = "picture.pro_page";
    /** A place that is one row of the menu (ROW + its feature id), focused where its section shows it. */
    public static final String ROW = "row:";
    /** The place of the game menu (GameMenu.onRequest: the menu, or the stock note why not). */
    public static final String GAME_MENU_PLACE = "game_menu";
    /**
     * The place Back to the XGIMI system (lumen-menu XgimiSystemPage): Settings > About opens the old screen's address
     * (lumen-about XgimiSystemActivity), which asks the projector app for this place.
     */
    public static final String XGIMI_SYSTEM = "settings.xgimi_system";

    private MenuRequest() {}

    /** The menu place to show for a key action above, else the request's section (null = the card). */
    public static String place(String action, String section) {
        if (QUICK_3D.equals(action)) return FeatureId.PICTURE_3D.id;
        if (PICTURE_PRO.equals(action)) return PRO_PAGE;
        if (IRIS.equals(action)) return ROW + FeatureId.PICTURE_IRIS.id;
        if (BRIGHTNESS.equals(action)) return MenuSpec.LAMP;
        if (GAME_MODE.equals(action)) return MenuSpec.GAME;
        if (GAME_MENU.equals(action)) return GAME_MENU_PLACE;
        return section == null || section.isEmpty() ? null : section;
    }

    /** True for a place of the key actions above that a receiver passes to the menu as it is (not a Home section). */
    public static boolean keyPlace(String place) {
        return place != null && (place.startsWith(PAGE) || GAME_MENU_PLACE.equals(place) || MenuSpec.GAME.equals(place)
                || MenuSpec.LAMP.equals(place) || PRO_PAGE.equals(place) || place.startsWith(ROW));
    }

    /** True for an action a request receiver of the menu answers besides its own (the key actions above). */
    public static boolean ours(String action) {
        return QUICK_3D.equals(action) || PICTURE_PRO.equals(action) || BRIGHTNESS.equals(action)
                || GAME_MODE.equals(action) || GAME_MENU.equals(action) || IRIS.equals(action);
    }
}
