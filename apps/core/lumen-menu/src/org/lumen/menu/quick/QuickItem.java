// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu.quick;

import java.util.List;

/**
 * One entry of the editor's catalogue: an id, its kind, the group the editor lists it under and the All
 * settings category whose page has it as a row (any setting of the full menu can be on the card).
 */
public final class QuickItem {
    public final String id;
    public final ItemKind kind;
    /** The group of the editor's list: the row's All settings category, else the item's section (general for the rest). */
    public final String group;
    /** The All settings category whose page lists it (a row of a page counts for the page's category), or null. */
    public final String section;
    /** What the search finds it by besides its name. */
    public final String words;
    /** A Store module's row: the menu rows it stands beside (ModuleRows places), first shown wins; null for everything else. */
    public final List<String> beside;

    private QuickItem(String id, ItemKind kind, String group, String section, String words, List<String> beside) {
        this.id = id;
        this.kind = kind;
        this.group = group;
        this.section = section;
        this.words = words;
        this.beside = beside;
    }

    /** Something that is no row of All settings, in {@code group} of the editor. */
    public static QuickItem of(String id, ItemKind kind, String group, String words) { return new QuickItem(id, kind, group, null, words, null); }

    /** A row or a section of the menu: the last word of its id finds it in every language ("memc"). */
    static QuickItem ofMenu(String id, ItemKind kind, String group, String section) { return new QuickItem(id, kind, group, section, lastWord(id), null); }

    /**
     * A menu row of a Store module (lumen-menu AddOnRows, key PACKAGE/ID): listed right after the first of the rows it stands beside that
     * the catalogue has (QuickCatalog.of), else under the category of its page (or General), with the looks of its kind.
     */
    public static QuickItem addOn(String key, ItemKind kind, String section, List<String> beside) {
        return new QuickItem(key, kind, section, section, lastWord(key), beside == null ? List.of() : beside);
    }

    private static String lastWord(String id) { return id.substring(id.lastIndexOf('.') + 1).replace('_', ' '); }

    /** The same item somewhere else in the list. */
    QuickItem in(String group, String section) { return new QuickItem(id, kind, group, section, words, beside); }

    /** The looks of its kind. */
    public List<Presentation> allowed() { return Presentations.of(kind); }

    public Presentation preferred() { return allowed().get(0); }

    public boolean allows(Presentation p) { return p != null && allowed().contains(p); }

    public boolean pinned() { return kind == ItemKind.PINNED; }

    @Override public String toString() { return id + " " + kind.name().toLowerCase() + " in " + group; }
}
