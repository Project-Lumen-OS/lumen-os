// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

/** What {@link FeatureId} says of a feature behind its name: its {@link Trait}s, the list of its options and what the menu shows besides. */
sealed interface Fact permits Trait, Choices, Fact.Tile, Fact.Icon, Fact.Line {
    /** Its name on a tile of the card, where that is another one than on its row. */
    record Tile(int text) implements Fact {}

    /** Its picture on a tile. A row without one has that of the page or the section it belongs to. */
    record Icon(int drawable) implements Fact {}

    /** A line of text under its row. */
    record Line(int text) implements Fact {}

    static Fact tile(int text) { return new Tile(text); }

    static Fact icon(int drawable) { return new Icon(drawable); }

    static Fact line(int text) { return new Line(text); }
}
