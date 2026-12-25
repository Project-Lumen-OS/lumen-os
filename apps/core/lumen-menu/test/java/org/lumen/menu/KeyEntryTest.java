// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;

/**
 * BACK on a place that a remote key opened (KeyEntry, MenuRequest.KEY) closes the menu at once, as the stock closes its settings when the page
 * that somebody outside opened is the only one. A page that the user opens from there goes back to it first. With the real menu: MenuBackTest.
 */
final class KeyEntryTest {
    private final KeyEntry e = new KeyEntry();

    @Test void withoutAKeyBackGoesUpOneLevel() {
        // no key: BACK goes up one level everywhere (the card, a popup, a page above it)
        for (int d = 1; d <= 4; d++) assertWithMessage("no key: BACK at depth " + d + " goes up one level").that(e.backCloses(d)).isFalse();
    }

    @Test void backClosesThePopupThatAKeyOpened() {
        // the 3D action from a closed menu: the card and the 3D popup (depth 2); one BACK closes
        e.opened(2);
        assertWithMessage("a key's popup: BACK closes the menu").that(e.backCloses(2)).isTrue();
        assertWithMessage("the card under it is not the key's page").that(e.backCloses(1)).isFalse();
        // the user opens a page from the key's popup (depth 3): BACK goes back to the popup, then closes
        assertWithMessage("a page the user opened above the key's page: BACK goes back to it").that(e.backCloses(3)).isFalse();
        e.popped(2);
        assertWithMessage("back on the key's page: the next BACK closes").that(e.backCloses(2)).isTrue();

        // LEFT from the key's popup goes to the card: the key's page is left, the menu is the user's own from then on
        e.popped(1);
        assertWithMessage("after LEFT to the card, another popup at the same depth goes back to the card").that(e.backCloses(2)).isFalse();
        assertWithMessage("the card itself needs no rule (BACK closes it anyway)").that(e.backCloses(1)).isFalse();
    }

    @Test void backClosesThePageThatAKeyOpened() {
        // the Professional settings action: the picture popup, the picture page, the professional page (depth 3)
        e.opened(3);
        assertWithMessage("a key's page above its section: BACK on it closes").that(e.backCloses(3) && !e.backCloses(2)).isTrue();
        e.popped(2);                                          // a LEFT on the professional page
        assertWithMessage("left below the key's page: the rule is gone").that(!e.backCloses(2) && !e.backCloses(3)).isTrue();
    }

    @Test void theCardAndAFreshWindowNeedNoRule() {
        // a key that opened the card (or the brightness bar) needs no rule; clear() drops it (a fresh window)
        e.opened(1);
        assertWithMessage("a key that opened the card: nothing to close early").that(e.backCloses(1)).isFalse();
        e.opened(2);
        e.clear();
        assertWithMessage("clear: BACK goes up one level again").that(e.backCloses(2)).isFalse();
        e.opened(0);
        assertWithMessage("depth 0 (no window) is no entry").that(!e.backCloses(0) && !e.backCloses(1)).isTrue();
    }

    @Test void allSettingsOpenedByAKeyCloseFromTheListAndTheRail() {
        // All settings opened by the settings button on Picture (depth 2, the focus in the list): one BACK closes, from the
        // list and, after LEFT, from the rail
        e.opened(2);
        assertWithMessage("All settings by a key: BACK closes from its list and from the rail").that(e.backCloses(2, true) && e.backCloses(2, false)).isTrue();
        // the user goes from the rail into a list (another category or the same one): BACK leads to the rail, then closes
        e.entered();
        assertWithMessage("a list the user went into from the rail: BACK goes up to the rail").that(e.backCloses(2, true)).isFalse();
        assertWithMessage("the next BACK, on the rail, closes the menu").that(e.backCloses(2, false)).isTrue();
        assertWithMessage("a page opened from that list: BACK goes back to the list").that(!e.backCloses(3, true) && !e.backCloses(3, false)).isTrue();
        e.opened(2);
        assertWithMessage("the next press of a key opens its page anew: BACK closes").that(e.backCloses(2, true)).isTrue();
        e.entered();
        e.popped(1);
        assertWithMessage("LEFT from the rail to the card: the rule is gone everywhere").that(!e.backCloses(2, true) && !e.backCloses(2, false)).isTrue();
    }

    @Test void thePlaceOfAKeyIsMarkedOnce() {
        // MenuRequest.KEY: the place a remote key opened, carried through every family's receiver to the menu
        assertWithMessage("a key that opens the card stays the card (null)").that(MenuRequest.key(null)).isNull();
        assertWithMessage("key(place) marks the place").that(MenuRequest.key("picture")).isEqualTo(MenuRequest.KEY + "picture");
        assertWithMessage("byKey: only a marked place")
                .that(MenuRequest.byKey(MenuRequest.key("picture")) && !MenuRequest.byKey("picture") && !MenuRequest.byKey(null)).isTrue();
        assertWithMessage("unkey: the place itself, a plain place unchanged")
                .that("picture".equals(MenuRequest.unkey(MenuRequest.key("picture"))) && "picture".equals(MenuRequest.unkey("picture"))).isTrue();
        assertWithMessage("unkey of an empty mark: the card").that(MenuRequest.unkey(MenuRequest.KEY) == null && MenuRequest.unkey(null) == null).isTrue();
        assertWithMessage("a place is marked once").that(MenuRequest.key(MenuRequest.key("picture"))).isEqualTo(MenuRequest.key("picture"));
    }

    @Test void everyActionOfARemoteKeyIsAPlaceOfAKey() {
        // every remote key action of the stock custom keys is a key's place (the TITAN keys 1-4 and the 3D key)
        String[] acts = {MenuRequest.QUICK_3D, MenuRequest.PICTURE_PRO, MenuRequest.BRIGHTNESS, MenuRequest.GAME_MODE,
                MenuRequest.GAME_MENU, MenuRequest.IRIS};
        for (String act : acts) {
            assertWithMessage(act + " is a key action").that(MenuRequest.ours(act)).isTrue();
            String p = MenuRequest.place(act, null);
            assertWithMessage(act + ": its place is a key's place (" + p + ")").that(MenuRequest.byKey(p)).isTrue();
        }
        assertWithMessage("the 3D action still opens the 3D popup")
                .that(FeatureId.PICTURE_3D.id).isEqualTo(MenuRequest.unkey(MenuRequest.place(MenuRequest.QUICK_3D, null)));
        assertWithMessage("the Professional settings action still opens its page")
                .that(MenuRequest.unkey(MenuRequest.place(MenuRequest.PICTURE_PRO, null))).isEqualTo(MenuRequest.PRO_PAGE);
        // a Home tile or an old address is not a key's place: BACK keeps going up one level there
        assertWithMessage("a Home tile is no key's place").that(MenuRequest.byKey(MenuRequest.place(MenuRequest.SHOW_PANEL, "picture"))).isFalse();
        assertWithMessage("a Home tile keeps its section").that(MenuRequest.place(MenuRequest.SHOW_PANEL, "picture")).isEqualTo("picture");
        assertWithMessage("an empty section is the card")
                .that(MenuRequest.place(MenuRequest.SHOW_PANEL, "") == null && MenuRequest.place(MenuRequest.SHOW_PANEL, null) == null).isTrue();
    }

    @Test void theStoreNamesARowOfAModule() {
        // the Lumen Store's pin places for a module's own row: carried as the request's section, never a key's place
        String quick = MenuRequest.PIN_QUICK + "org.lumen.module.dynamiclight/dynamic_light";
        String keys = MenuRequest.PIN_KEYS + "org.lumen.module.dynamiclight/dynamic_light";
        assertWithMessage("pin: the quick menu place names the module row")
                .that("org.lumen.module.dynamiclight/dynamic_light".equals(MenuRequest.pinQuick(quick)) && MenuRequest.pinKeys(quick) == null).isTrue();
        assertWithMessage("pin: the remote key place names the module row")
                .that("org.lumen.module.dynamiclight/dynamic_light".equals(MenuRequest.pinKeys(keys)) && MenuRequest.pinQuick(keys) == null).isTrue();
        assertWithMessage("pin: only PACKAGE/ID with both parts is a module row")
                .that(MenuRequest.pinQuick(MenuRequest.PIN_QUICK) == null && MenuRequest.pinQuick(MenuRequest.PIN_QUICK + "pkg") == null
                        && MenuRequest.pinQuick(MenuRequest.PIN_QUICK + "pkg/") == null && MenuRequest.pinQuick(MenuRequest.PIN_QUICK + "/id") == null
                        && MenuRequest.pinKeys(null) == null && MenuRequest.pinQuick("picture") == null).isTrue();
        assertWithMessage("pin: the request's section passes as it is, never a key's place")
                .that(quick.equals(MenuRequest.place(MenuRequest.SHOW_PANEL, quick))
                        && !MenuRequest.byKey(MenuRequest.place(MenuRequest.SHOW_PANEL, keys))).isTrue();
    }
}
