// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

/**
 * The menu's own look the user picks in General: which side of the screen the menu sits on, a compact size that fits more rows on a
 * page, and whether LEFT and RIGHT change a value at once or only after OK. The same settings on every projector, stored by the app
 * (module settings, no device call). Plain Java: the tokens and what they mean, the app keeps the stored text.
 */
public final class MenuLook {
    private MenuLook() {}

    public static final String LEFT = "left", RIGHT = "right", NORMAL = "normal", COMPACT = "compact", AT_ONCE = "at_once", AFTER_OK = "after_ok";
    /** The size of everything in the compact menu: the page gets taller by the same factor, so more rows fit. */
    public static final float COMPACT_SCALE = 0.85f; // theme: = Theme.Focus.COMPACT

    /** A stored side as a token; anything unknown (nothing stored yet) is the left side, the menu's place so far. */
    public static String side(String stored) { return side(stored, false); }

    /**
     * A stored side as a token; with nothing (or junk) stored the menu starts where reading starts: left, or right in a
     * right-to-left language, where the whole menu is then mirrored.
     */
    public static String side(String stored, boolean rtl) {
        return RIGHT.equals(stored) || LEFT.equals(stored) ? stored : rtl ? RIGHT : LEFT;
    }

    /** A stored size as a token; anything unknown is the normal size. */
    public static String density(String stored) { return COMPACT.equals(stored) ? COMPACT : NORMAL; }

    /** A stored way of the arrows as a token; anything unknown is at once, as it was before there was a choice. */
    public static String arrows(String stored) { return AFTER_OK.equals(stored) ? AFTER_OK : AT_ONCE; }

    /** True when the menu sits on the right side. */
    public static boolean right(String stored) { return RIGHT.equals(side(stored)); }

    /** The drawing scale of the menu for a stored size (1 for normal). */
    public static float scale(String stored) { return COMPACT.equals(density(stored)) ? COMPACT_SCALE : 1f; }
}
