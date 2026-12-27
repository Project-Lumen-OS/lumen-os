// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.ui;

/**
 * How long a panel stays without a key, for every panel of the projector app on every projector, and why the times differ. Each key begins the
 * time anew. A new panel takes one of these; a new time belongs here with its reason.
 */
public enum Stay {
    /**
     * Until BACK, HOME, another panel, or the end of what it shows. For a panel that is the thing the user looks at (the light of the Play 6 as a
     * lamp, its speaker, its lens as a night light), for the manual focus, whose user looks at the picture while the stock's own short time
     * runs out, for a question that waits for a plug, for the card about an unknown firmware, which has to be read once, and for the cards of the geometry
     * whose stock has no time ({@code CardVendor.closesIdle}).
     */
    OPEN(0),
    /** A page of the menu (stock SettingActionContract.SHOW_TIME). */
    MENU(60_000),
    /**
     * Zoom and rotation where the card is an overlay over whatever plays, on the gmpf projectors and the Play 6: until it closes the vendor keeps a
     * session with its motors open and the keystone after a move paused, so one that somebody forgot ends by itself. On the MT9681 projectors the
     * card is an activity that ends with HOME, and their stock has no time for it: {@link #OPEN}.
     */
    ADJUSTMENT(60_000),
    /** The same with four corners to set one after the other. */
    CORNERS(120_000),
    /** The bar of the brightness key, over the film. */
    KEY_BAR(2_500),
    /** The bar of one picture setting: the picture has to be seen without it. */
    PICTURE_BAR(3_000),
    /** The round tiles of the power key (stock PowerDialog MSG_CANCEL_POWER_DIALOG), longer than the 15 s that they count down. */
    POWER_TILES(20_000),
    /** A question or a small card in the middle. */
    QUESTION(30_000),
    /** A notice that needs no answer. */
    NOTICE(10_000),
    /** The game menu, as the stock's: over a game it goes soon, and stays longer the first time, when it opened by itself. */
    GAME_MENU(10_000), GAME_MENU_FIRST(30_000),
    /** The pairing of the remote: the user looks for the remote and its keys first. */
    PAIRING(120_000);

    /** Milliseconds, 0 = no end. */
    public final long ms;

    Stay(long ms) { this.ms = ms; }
}
