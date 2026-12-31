// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.MenuState;
import org.lumen.menu.quick.QuickItem;

import java.util.List;
import java.util.Set;

/**
 * Something that has tiles for the quick menu: which ones, what each of them is called and says now, and what OK does. The card and the editor
 * behind the pencil know nothing else about a tile. {@link QuickSources} has the list of them. Main thread; what a source has to ask Android it
 * reads on a thread of its own, and until then it answers with what it knew last.
 */
interface QuickSource {
    /** What it has now, in the order of the editor's list. An id is stored in the user's menu, so it stays the same for ever. */
    List<QuickItem> items();

    CharSequence title(String id);

    /** Null: that of the setting or the section with this id, else of the page of All settings that it stands on. */
    default TileIcon icon(String id) { return null; }

    /** What the tile says while the projector has the values {@code st} (null: none were read). */
    Face now(String id, MenuState st);

    /** OK on the tile. */
    void press(String id);

    /** What a held OK does, null: it is free, and the card opens the editor with the tile. */
    default Runnable held(String id) { return null; }

    /** What RIGHT on the last tile of a line opens beside the card, null: nothing. */
    default Runnable panel(String id) { return null; }

    /** As a row of the list it has a chevron. */
    default boolean leads(String id) { return panel(id) != null; }

    /** The item as a slider of the card, null: it cannot be one. */
    default CardSliderRow slider(String id) { return null; }

    /**
     * Whoever has to ask for its items asks again now and tells the {@link Card} what is new: for {@code ids}, those of the user's menu (some of
     * them may have nothing behind them now), or for {@code every} item while the editor lists them. Returns at once.
     */
    default void look(Set<String> ids, boolean every) { }

    /** Runs {@code then} once what {@link #look} asked for has been answered: now, when nothing is on its way. */
    default void settled(Runnable then) { then.run(); }

    /** The card came on screen, or went: what is seen there follows by itself in between. */
    default void watch(boolean on) { }

    /** Who shows the tiles. Main thread. */
    interface Card {
        /** There are other items than before, or one of them has another name or icon. */
        void replaced();

        /** The same items say something else. */
        void changed();
    }

    /**
     * What a tile says now.
     *
     * @param value  the words under the name
     * @param state  what a small tile says with the focus in place of its name, null: the name
     * @param active something is on: the dot of a small tile
     * @param usable false: OK would do nothing now, the tile is grey
     * @param icon   in place of the item's own, null: that one
     * @param turn   when it becomes another word the icon moves once; null while it is not known
     */
    record Face(CharSequence value, CharSequence state, boolean active, boolean usable, TileIcon icon, String turn) {
        static final Face PLAIN = says(null);
        /** Nobody can say anything about the tile now, and OK does nothing. */
        static final Face UNKNOWN = new Face(null, null, false, false, null, null);

        static Face says(CharSequence value) { return new Face(value, null, false, true, null, null); }
    }
}
