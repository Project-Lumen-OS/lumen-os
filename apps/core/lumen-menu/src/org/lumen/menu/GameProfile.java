// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The game menu of one model ("game_menu" of its {@link MenuProfile}): the items of the dock and what its stock has of their values. What an
 * item is stands in lumen-gamemenu (GmItem).
 */
public final class GameProfile {
    /** The items in the order of the dock; a profile names some of them in this order. */
    public static final List<String> ITEMS = List.of("lat", "vrr", "hfr", "fs", "pic", "cs", "dark", "sr", "ar", "so", "hdr", "snd", "aim", "fps", "theme");
    /** The colour spaces in menu order; a profile names some of them in this order, all of them without a word. */
    public static final List<String> COLOUR_SPACES = List.of("native", "bt2020", "adobe", "p3", "bt709");
    /**
     * Stock game sound values in menu order (wire 190 + index); a profile names the first ones,
     * at least three (off, surround, story; some stocks add clarity 193, balanced 194).
     */
    public static final List<String> SOUNDS = List.of("off", "surround", "story", "clarity", "balanced");
    /** Pictures of the device on the card. */
    private static final Set<String> THEMES = Set.of("ps", "xbox", "switch", "pad", "apple", "windows", "computer");
    private static final Set<String> KEYS = Set.of("enabled", "items", "themes", "cec_detect", "gated", "sound", "vrr_top_speed", "cs", "ar_wide");

    /** No game menu, also that of a broken profile. */
    static final GameProfile NONE = new GameProfile();

    public final boolean on;
    public final List<String> items;
    /** Items hidden until their getter answered in range on this unit (super resolution). */
    public final List<String> gated;
    /** The game sounds of the stock, and whether the profile names them. */
    public final List<String> sounds;
    public final boolean soundsNamed;
    public final List<String> colourSpaces;
    /** The wire values of 21:9 and 32:9, empty when the model offers none. */
    public final List<Integer> wide;
    public final List<String> themes;
    public final boolean cecDetect;
    /** VRR may go on only at top speed (stock feature support_vrr_only_at_top_speed). */
    public final boolean vrrTopSpeed;

    private GameProfile() {
        on = soundsNamed = cecDetect = vrrTopSpeed = false;
        items = gated = themes = List.of();
        sounds = SOUNDS.subList(0, 3);
        colourSpaces = COLOUR_SPACES;
        wide = List.of();
    }

    private GameProfile(MenuProfile p, Map<String, Object> m) {
        on = true;
        items = p.tokens(m.get("items"), "game_menu.items");
        if (items.isEmpty() || !inOrder(items, ITEMS)) p.problem("game_menu.items: " + items + " are not some of " + ITEMS + " in that order");
        gated = m.containsKey("gated") ? p.tokens(m.get("gated"), "game_menu.gated") : List.of();
        if (!items.containsAll(gated)) p.problem("game_menu.gated: " + gated + " are not all items");
        for (String[] need : new String[][] {{"sound", "snd"}, {"cs", "cs"}, {"ar_wide", "ar"}, {"vrr_top_speed", "vrr"}, {"vrr_top_speed", "lat"}}) {
            if (m.containsKey(need[0]) && !items.contains(need[1])) p.problem("game_menu." + need[0] + " without the " + need[1] + " item");
        }
        soundsNamed = m.containsKey("sound");
        sounds = soundsNamed ? p.tokens(m.get("sound"), "game_menu.sound") : NONE.sounds;
        if (sounds.size() < 3 || sounds.size() > SOUNDS.size() || !sounds.equals(SOUNDS.subList(0, sounds.size()))) p.problem("game_menu.sound: " + sounds + " are not the first of " + SOUNDS + ", at least three");
        colourSpaces = m.containsKey("cs") ? p.tokens(m.get("cs"), "game_menu.cs") : NONE.colourSpaces;
        if (colourSpaces.isEmpty() || !inOrder(colourSpaces, COLOUR_SPACES)) p.problem("game_menu.cs: " + colourSpaces + " are not some of " + COLOUR_SPACES + " in that order");
        wide = m.containsKey("ar_wide") ? wide(p, m.get("ar_wide")) : List.of();
        themes = p.tokens(m.get("themes"), "game_menu.themes");
        if (!THEMES.containsAll(themes)) p.problem("game_menu.themes: " + themes + " are not all of " + THEMES);
        cecDetect = yes(p, m, "cec_detect");
        vrrTopSpeed = m.containsKey("vrr_top_speed") && yes(p, m, "vrr_top_speed");
    }

    /** The stock changes the colour space in a game too: its game menu has the item. */
    public boolean colourSpace() { return items.contains("cs"); }

    /** {@code said} of the profile {@code p}, which hears what is wrong with it. */
    static GameProfile read(MenuProfile p, Object said) {
        Map<String, Object> m = p.object(said, "game_menu", KEYS);
        if (m == null) return NONE;
        if (yes(p, m, "enabled")) return new GameProfile(p, m);
        if (m.containsKey("items") || m.containsKey("themes")) p.problem("game_menu: items/themes without enabled");
        return NONE;
    }

    private static boolean inOrder(List<String> some, List<String> all) {
        List<String> want = new ArrayList<>(all);
        want.retainAll(some);
        return want.equals(some);
    }

    private static boolean yes(MenuProfile p, Map<String, Object> m, String key) {
        if (!(m.get(key) instanceof Boolean)) p.problem("game_menu." + key + " must be true or false");
        return Boolean.TRUE.equals(m.get(key));
    }

    private static List<Integer> wide(MenuProfile p, Object said) {
        List<Integer> out = new ArrayList<>();
        for (Object wire : p.list(said, "game_menu.ar_wide")) out.add((int) p.num(wire, "game_menu.ar_wide"));
        if (out.size() != 2 || out.stream().anyMatch(wire -> wire < 0 || wire > 15)) p.problem("game_menu.ar_wide: " + out + " are not two wire values 0..15");
        return out;
    }
}
