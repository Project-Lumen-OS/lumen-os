// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

/**
 * What a tile's OK does when the quick menu's own idea of its window and the window on screen disagree. TITAN Noir Max
 * user, beta25 (twice): the card opened, its sliders moved, every tile (picture, Settings, Network) did nothing and
 * nothing was logged until a restart. The tile's press reached MenuController.onTile, which returned silently while its
 * window field was not the window on screen (a window of the activity host dropped while it waited for its activity
 * never told the menu it closed) or while a pencil editor whose sheet was gone still claimed the OK.
 *
 * <p>The press itself is the proof: a tile is only pressed in the window on screen that holds the card. So that window
 * is taken as the menu's own ({@link Act#ADOPT}), an editor without its sheet ends ({@link Act#END_EDITOR}), and an
 * ignored press is logged. Plain Java.
 */
public final class TileGate {
    private TileGate() {}

    public enum Act {
        /** The tile does its job. */
        RUN,
        /** The window on screen holding the card becomes the menu's window, then the rule again. */
        ADOPT,
        /** The pencil editor's sheet is not on screen any more: the editor ends (as Готово), then the tile runs. */
        END_EDITOR,
        /** The pencil editor shows its sheet: it takes OK itself. */
        EDITOR,
        /** No window of the menu on screen (closed during the press). */
        CLOSED
    }

    /**
     * @param ownShowing   the menu's own window field shows
     * @param cardElsewhere the host's window on screen is another window of this menu, the one holding the card
     * @param editing      the pencil editor is open in the menu's window
     * @param editorSeen   its sheet is in that window
     */
    public static Act of(boolean ownShowing, boolean cardElsewhere, boolean editing, boolean editorSeen) {
        if (cardElsewhere) return Act.ADOPT;
        if (!ownShowing) return Act.CLOSED;
        if (editing) return editorSeen ? Act.EDITOR : Act.END_EDITOR;
        return Act.RUN;
    }
}
