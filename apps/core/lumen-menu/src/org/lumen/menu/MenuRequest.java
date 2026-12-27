// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import java.util.Map;

/**
 * Requests that open a place of the menu from outside it: a SHOW_PANEL of another app names a section, the remote's
 * 3D key (lumen-remote key action "3d", vendors/xgimi/remotes/key_actions.tsv: it sends {@link #QUICK_3D} to the projector
 * app) opens the 3D popup beside its tile, the other key actions of the stock custom keys open their place. A device's
 * request receiver asks {@link #place} and shows that place: MenuController.show alone knows which places the menu has.
 */
public final class MenuRequest {
    /**
     * The projector app's menu request (the round button of Lumen Home, an old screen's address, the menu itself after a new system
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
     * The place of the picture's professional settings (stock image/mode_setting, the page under the picture mode:
     * picture.settings or picture.pro of the profile), MenuWindow.showProPage.
     */
    public static final String PRO_PAGE = "picture.pro_page";
    /** A place that is one row of the menu (ROW + its feature id), focused where its section shows it. */
    public static final String ROW = "row:";
    /**
     * A place that is the page one row opens (ROW_PAGE + the row's feature id), above the popup of the row's section,
     * BACK going to the row (MenuWindow.showRowPage): the screen tip's OK (core video/VideoCards).
     */
    public static final String ROW_PAGE = "rowpage:";
    /** The place of the game menu (GameMenuEntry.onRequest: the menu, or the stock note why not). */
    public static final String GAME_MENU_PLACE = "game_menu";
    /** The place of the way back to the system of the maker (StockSystemPage), which Settings > About opens. */
    public static final String STOCK_SYSTEM = "settings.xgimi_system";
    /**
     * The mark of a place a remote key opened (the key actions above, the picture keys, the keystone key): BACK on the
     * page it opened closes the menu at once, as stock (KeyEntry). MenuController.show takes it off. What another app opens is never marked.
     */
    public static final String KEY = "key:";
    /**
     * The Lumen Store's pin requests for a module's own menu row (the user can pin a module's row to
     * the quick menu or a favourite remote key; rows.tsv {@code pin ID quick keys}): {@link #PIN_QUICK} + PACKAGE/ID puts
     * the row on the user's quick menu where the card has room and shows the card, {@link #PIN_KEYS} + PACKAGE/ID waits
     * for the remote key that is to run it (Remote buttons). A projector app that predates them shows the card.
     */
    public static final String PIN_QUICK = "pin:quick:", PIN_KEYS = "pin:keys:";

    private MenuRequest() {}

    /** What stands behind {@code prefix} ({@link #PAGE}, {@link #ROW}, {@link #ROW_PAGE}) in {@code place}, null for a place of another kind. */
    public static String after(String place, String prefix) {
        return place != null && place.startsWith(prefix) ? place.substring(prefix.length()) : null;
    }

    /** The PACKAGE/ID of a {@link #PIN_QUICK} place, else null. */
    public static String pinQuick(String place) {
        return pinned(place, PIN_QUICK);
    }

    /** The PACKAGE/ID of a {@link #PIN_KEYS} place, else null. */
    public static String pinKeys(String place) {
        return pinned(place, PIN_KEYS);
    }

    /** A module row's key after {@code prefix}: PACKAGE/ID with both parts present, else null. */
    private static String pinned(String place, String prefix) {
        String key = after(place, prefix);
        int slash = key == null ? -1 : key.indexOf('/');
        return slash > 0 && slash < key.length() - 1 ? key : null;
    }

    /** {@code place} as a remote key opened it; null (the card) stays null, a marked place stays as it is. */
    public static String key(String place) {
        return place == null || byKey(place) ? place : KEY + place;
    }

    /** True for a place a remote key opened ({@link #key}). */
    public static boolean byKey(String place) {
        return place != null && place.startsWith(KEY);
    }

    /** The place without the key's mark; an empty one is the card (null), an unmarked place is returned as it is. */
    public static String unkey(String place) {
        if (!byKey(place)) return place;
        String p = place.substring(KEY.length());
        return p.isEmpty() ? null : p;
    }

    /** The place that each key action opens. */
    private static final Map<String, String> ACTIONS = Map.of(QUICK_3D, FeatureId.PICTURE_3D.id, PICTURE_PRO, PRO_PAGE, IRIS, ROW + FeatureId.PICTURE_IRIS.id,
            BRIGHTNESS, MenuSpec.LAMP, GAME_MODE, MenuSpec.GAME, GAME_MENU, GAME_MENU_PLACE);

    /** The menu place to show for a key action above (a key's place, {@link #key}), else the request's section (null = the card). */
    public static String place(String action, String section) {
        if (ours(action)) return key(ACTIONS.get(action));
        return section == null || section.isEmpty() || KEY.equals(section) ? null : section;
    }

    /** True for an action a request receiver of the menu answers besides its own (the key actions above). */
    public static boolean ours(String action) { return action != null && ACTIONS.containsKey(action); }
}
