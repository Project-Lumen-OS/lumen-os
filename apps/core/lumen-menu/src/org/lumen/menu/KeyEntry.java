// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

/**
 * BACK on the page a remote key opened closes the menu at once (a key action of the stock custom keys, the picture keys,
 * the keystone key: MenuRequest.KEY). Stock newsettings SettingTreeCell.pageBack closes the settings window when its page
 * stack holds the one page an outside caller opened (OpenPageFactory.isOpenSingleFromOut, log "pageStack ... page opened
 * by a third party: settings closed"); a page the user opens from there goes back to it first. TITAN Noir Max user,
 * beta19: "the quick settings buttons 1-4 work, but BACK has to be pressed twice, it returns to the main menu first".
 *
 * <p>The menu window's page stack counts the card as depth 1. {@link #opened} names the depth of the key's page, BACK
 * there closes ({@link #backCloses(int)}); a pop below it (LEFT back to the card, a new open of the window's stack)
 * drops the rule, so the menu is the user's own from then on.
 *
 * <p>In All settings the rail at the side is the level above every list. Once the user went into a list from the rail
 * ({@link #entered}) the list is no longer the page the key opened: BACK there goes up to the rail, and BACK on the rail
 * closes, as the stock window. Plain Java, one per menu window, main thread.
 */
public final class KeyEntry {
    /** Depth of the page the key opened, 0 when none. */
    private int depth;
    /** The user went into a list of All settings from its rail since the key opened the page. */
    private boolean entered;

    /** A remote key opened the page now on top at {@code depth}; the card (1) or no window (0) needs no rule. */
    public void opened(int depth) {
        this.depth = depth > 1 ? depth : 0;
        entered = false;
    }

    /** The stack went down to {@code depth}: below the key's page the rule is gone. */
    public void popped(int depth) {
        if (depth < this.depth) this.depth = 0;
    }

    /** The user went from the rail of All settings into a list, of the key's category or of another one. */
    public void entered() {
        entered = true;
    }

    /** No key's page any more (a fresh open of the window). */
    public void clear() {
        depth = 0;
    }

    /** BACK at {@code depth}: true when it is the key's page, so the menu closes instead of going up one level. */
    public boolean backCloses(int depth) {
        return this.depth > 0 && depth == this.depth;
    }

    /** The same with All settings on screen: {@code inList} is the focus in a list, else it is on the rail. */
    public boolean backCloses(int depth, boolean inList) {
        return backCloses(depth) && !(inList && entered);
    }
}
