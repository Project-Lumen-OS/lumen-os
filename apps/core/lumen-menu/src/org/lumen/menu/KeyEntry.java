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
 * there closes ({@link #backCloses}); a pop below it (LEFT back to the card, a new open of the window's stack) drops the
 * rule, so the menu is the user's own from then on. Plain Java, one per menu window, main thread.
 */
public final class KeyEntry {
    /** Depth of the page the key opened, 0 when none. */
    private int depth;

    /** A remote key opened the page now on top at {@code depth}; the card (1) or no window (0) needs no rule. */
    public void opened(int depth) {
        this.depth = depth > 1 ? depth : 0;
    }

    /** The stack went down to {@code depth}: below the key's page the rule is gone. */
    public void popped(int depth) {
        if (depth < this.depth) this.depth = 0;
    }

    /** No key's page any more (a fresh open of the window). */
    public void clear() {
        depth = 0;
    }

    /** BACK at {@code depth}: true when it is the key's page, so the menu closes instead of going up one level. */
    public boolean backCloses(int depth) {
        return this.depth > 0 && depth == this.depth;
    }
}
