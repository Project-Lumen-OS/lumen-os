// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

/**
 * Host test of BACK on a place a remote key opened (KeyEntry, MenuRequest.KEY), run by test/run.sh. TITAN Noir Max user
 * (beta19): "the quick settings buttons 1-4 work, but BACK has to be pressed twice to close the menu, BACK returns to
 * the main menu first". Stock newsettings SettingTreeCell.pageBack closes the settings window when its page stack holds
 * the one page an outside caller opened (a remote key, a custom key's function); a page the user opens from there goes
 * back to it first. Test/ui/key_back_walk.py proves the same with remote keys on the emulator.
 */
public final class KeyEntryTest {
    private static int pass, fail;

    private static void check(boolean ok, String what) {
        if (ok) { pass++; System.out.println("ok   " + what); } else { fail++; System.out.println("FAIL " + what); }
    }

    public static void main(String[] a) {
        // no key: BACK goes up one level everywhere (the card, a popup, a page above it)
        KeyEntry e = new KeyEntry();
        for (int d = 1; d <= 4; d++) check(!e.backCloses(d), "no key: BACK at depth " + d + " goes up one level");

        // the 3D action from a closed menu: the card and the 3D popup (depth 2); one BACK closes
        e.opened(2);
        check(e.backCloses(2), "a key's popup: BACK closes the menu");
        check(!e.backCloses(1), "the card under it is not the key's page");
        // the user opens a page from the key's popup (depth 3): BACK goes back to the popup, then closes
        check(!e.backCloses(3), "a page the user opened above the key's page: BACK goes back to it");
        e.popped(2);
        check(e.backCloses(2), "back on the key's page: the next BACK closes");

        // LEFT from the key's popup goes to the card: the key's page is left, the menu is the user's own from then on
        e.popped(1);
        check(!e.backCloses(2), "after LEFT to the card, another popup at the same depth goes back to the card");
        check(!e.backCloses(1), "the card itself needs no rule (BACK closes it anyway)");

        // the Professional settings action: the picture popup, the picture page, the professional page (depth 3)
        e.opened(3);
        check(e.backCloses(3) && !e.backCloses(2), "a key's page above its section: BACK on it closes");
        e.popped(2);                                          // a LEFT on the professional page
        check(!e.backCloses(2) && !e.backCloses(3), "left below the key's page: the rule is gone");

        // a key that opened the card (or the brightness bar) needs no rule; clear() drops it (a fresh window)
        e.opened(1);
        check(!e.backCloses(1), "a key that opened the card: nothing to close early");
        e.opened(2);
        e.clear();
        check(!e.backCloses(2), "clear: BACK goes up one level again");
        e.opened(0);
        check(!e.backCloses(0) && !e.backCloses(1), "depth 0 (no window) is no entry");

        // All settings opened by the settings button on Picture (depth 2, the focus in the list): one BACK closes, from the
        // list and, after LEFT, from the rail
        e.opened(2);
        check(e.backCloses(2, true) && e.backCloses(2, false), "All settings by a key: BACK closes from its list and from the rail");
        // the user goes from the rail into a list (another category or the same one): BACK leads to the rail, then closes
        e.entered();
        check(!e.backCloses(2, true), "a list the user went into from the rail: BACK goes up to the rail");
        check(e.backCloses(2, false), "the next BACK, on the rail, closes the menu");
        check(!e.backCloses(3, true) && !e.backCloses(3, false), "a page opened from that list: BACK goes back to the list");
        e.opened(2);
        check(e.backCloses(2, true), "the next press of a key opens its page anew: BACK closes");
        e.entered();
        e.popped(1);
        check(!e.backCloses(2, true) && !e.backCloses(2, false), "LEFT from the rail to the card: the rule is gone everywhere");
        e.clear();

        // MenuRequest.KEY: the place a remote key opened, carried through every family's receiver to the menu
        check(MenuRequest.key(null) == null, "a key that opens the card stays the card (null)");
        check(MenuRequest.key("picture").equals(MenuRequest.KEY + "picture"), "key(place) marks the place");
        check(MenuRequest.byKey(MenuRequest.key("picture")) && !MenuRequest.byKey("picture") && !MenuRequest.byKey(null),
                "byKey: only a marked place");
        check("picture".equals(MenuRequest.unkey(MenuRequest.key("picture"))) && "picture".equals(MenuRequest.unkey("picture")),
                "unkey: the place itself, a plain place unchanged");
        check(MenuRequest.unkey(MenuRequest.KEY) == null && MenuRequest.unkey(null) == null, "unkey of an empty mark: the card");
        check(MenuRequest.key(MenuRequest.key("picture")).equals(MenuRequest.key("picture")), "a place is marked once");
        // every remote key action of the stock custom keys is a key's place (the TITAN keys 1-4 and the 3D key)
        String[] acts = {MenuRequest.QUICK_3D, MenuRequest.PICTURE_PRO, MenuRequest.BRIGHTNESS, MenuRequest.GAME_MODE,
                MenuRequest.GAME_MENU, MenuRequest.IRIS};
        for (String act : acts) {
            check(MenuRequest.ours(act), act + " is a key action");
            String p = MenuRequest.place(act, null);
            check(MenuRequest.byKey(p), act + ": its place is a key's place (" + p + ")");
            if (!MenuRequest.QUICK_3D.equals(act)) check(MenuRequest.keyPlace(p), act + ": a receiver passes it on as it is");
        }
        check(FeatureId.PICTURE_3D.id.equals(MenuRequest.unkey(MenuRequest.place(MenuRequest.QUICK_3D, null))),
                "the 3D action still opens the 3D popup");
        check(MenuRequest.PRO_PAGE.equals(MenuRequest.unkey(MenuRequest.place(MenuRequest.PICTURE_PRO, null))),
                "the Professional settings action still opens its page");
        // a Home tile or an old address is not a key's place: BACK keeps going up one level there
        check(!MenuRequest.byKey(MenuRequest.place(MenuRequest.SHOW_PANEL, "picture")), "a Home tile is no key's place");
        check("picture".equals(MenuRequest.place(MenuRequest.SHOW_PANEL, "picture")), "a Home tile keeps its section");
        check(MenuRequest.place(MenuRequest.SHOW_PANEL, "") == null && MenuRequest.place(MenuRequest.SHOW_PANEL, null) == null,
                "an empty section is the card");
        // the Lumen Store's pin places for a module's own row: carried as the request's section, never a key's place
        String quick = MenuRequest.PIN_QUICK + "org.lumen.module.dynamiclight/dynamic_light";
        String keys = MenuRequest.PIN_KEYS + "org.lumen.module.dynamiclight/dynamic_light";
        check("org.lumen.module.dynamiclight/dynamic_light".equals(MenuRequest.pinQuick(quick)) && MenuRequest.pinKeys(quick) == null,
                "pin: the quick menu place names the module row");
        check("org.lumen.module.dynamiclight/dynamic_light".equals(MenuRequest.pinKeys(keys)) && MenuRequest.pinQuick(keys) == null,
                "pin: the remote key place names the module row");
        check(MenuRequest.pinQuick(MenuRequest.PIN_QUICK) == null && MenuRequest.pinQuick(MenuRequest.PIN_QUICK + "pkg") == null
                && MenuRequest.pinQuick(MenuRequest.PIN_QUICK + "pkg/") == null && MenuRequest.pinQuick(MenuRequest.PIN_QUICK + "/id") == null
                && MenuRequest.pinKeys(null) == null && MenuRequest.pinQuick("picture") == null,
                "pin: only PACKAGE/ID with both parts is a module row");
        check(quick.equals(MenuRequest.place(MenuRequest.SHOW_PANEL, quick)) && !MenuRequest.byKey(MenuRequest.place(MenuRequest.SHOW_PANEL, keys)),
                "pin: the request's section passes as it is, never a key's place");
        check(MenuRequest.addressed(quick) && MenuRequest.addressed(keys) && MenuRequest.addressed(MenuRequest.PAGE + "picture")
                && MenuRequest.addressed(MenuRequest.ROW + "settings.remote_keys") && MenuRequest.addressed(MenuRequest.ROW_PAGE + "x")
                && !MenuRequest.addressed("picture") && !MenuRequest.addressed(null) && !MenuRequest.addressed(MenuRequest.PIN_KEYS),
                "addressed: the menu's own address forms and the pin places, never a Home section name");

        System.out.println("KeyEntryTest: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
