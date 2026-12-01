// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The rule of a remote key given one professional picture setting (2026-11-30, lumen-menu ProKeys and ProBar):
 * which rows a key can take, what one press does with the row once it is read again, and what the remote's keys do on
 * the small bar. Plain Java (no Android), host tested (test/ProKeyRuleTest); ProKeys and ProBar only apply it.
 * <ul>
 *   <li>A switch flips and nothing shows ("если там проф настройка ON/OFF только - то надо просто включать и
 *       выключать, и все"); a slider, or a choice that steps in place, gets the bar; a row that opens a page of its own
 *       opens it in the menu; a header, a note or a one-shot action (reset) takes no key.</li>
 *   <li>A row stock keeps closed now (hidden, greyed, its page or itself refused) changes nothing.</li>
 *   <li>On the bar: LEFT / RIGHT step the setting (mirrored in a right to left language, as the menu's rows); OK, UP,
 *       DOWN close it on their release; every other key goes on (BACK closes through the window, media keys pass).</li>
 * </ul>
 */
public final class ProKeyRule {
    private ProKeyRule() {}

    /** What a press of the key does with its row. */
    public enum Kind { FLIP, BAR, OPEN }

    /** What a press does once the row is read again. */
    public enum Act { NOTHING, FLIP, BAR }

    /** Android key codes the bar answers (KeyEvent, inlined: this class runs without Android). */
    public static final int DPAD_UP = 19, DPAD_DOWN = 20, DPAD_LEFT = 21, DPAD_RIGHT = 22, DPAD_CENTER = 23, ENTER = 66,
            NUMPAD_ENTER = 160;
    /** The bar goes this long after the last key ("через ~3 с"). */
    public static final long HIDE_MS = 3_000;

    /**
     * What a row is to a key: a switch; a slider or a choice that steps in place ({@code adjustable}: no list of its
     * own); a row that opens a page ({@code nav} with its chevron; without one it runs something once: no key); else
     * nothing (null).
     */
    public static Kind kind(boolean toggle, boolean adjustable, boolean nav, boolean chevron) {
        if (toggle) return Kind.FLIP;
        if (adjustable) return Kind.BAR;
        if (nav && chevron) return Kind.OPEN;
        return null;
    }

    /** The row's name for a key, in page order without repeats (a second row of the same name is not offered). */
    public static List<Integer> offered(List<String> keys, List<Kind> kinds) {
        List<Integer> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < keys.size(); i++) {
            if (keys.get(i) == null || kinds.get(i) == null || !seen.add(keys.get(i))) continue;
            out.add(i);
        }
        return out;
    }

    /** A press of the key whose bar is on screen closes it and does nothing more. */
    public static boolean closesOwnBar(String shownKey, String pressed) {
        return shownKey != null && shownKey.equals(pressed);
    }

    /** After the read: a row closed now does nothing; a switch flips; a slider or a choice gets the bar. */
    public static Act act(Kind kind, boolean shown, boolean enabled, boolean refused, boolean locked) {
        if (kind == null || kind == Kind.OPEN || !shown || !enabled || refused || locked) return Act.NOTHING;
        return kind == Kind.FLIP ? Act.FLIP : Act.BAR;
    }

    /** The step of a key on the bar: RIGHT +1, LEFT -1, the other way round in a right to left language; else 0. */
    public static int step(int keyCode, boolean rtl) {
        int d = keyCode == DPAD_RIGHT ? 1 : keyCode == DPAD_LEFT ? -1 : 0;
        return rtl ? -d : d;
    }

    /** OK, UP and DOWN close the bar (on the release of a press it saw go down). */
    public static boolean closes(int keyCode) {
        return keyCode == DPAD_CENTER || keyCode == ENTER || keyCode == NUMPAD_ENTER || keyCode == DPAD_UP
                || keyCode == DPAD_DOWN;
    }

    /**
     * The rows a key can take on a professional page built from the profile (the X50 family's picture.settings): the
     * kind of the view MenuController.addRow makes for {@code f} there, null for none or a row that takes no key. A
     * choice of exactly off, on is a switch (eye protection with modes too); a choice with a list of its own (the
     * picture mode) or drawn as radio rows takes none; the picture sliders are one row each ({@link FeatureId#pq}).
     */
    public static Kind kindOf(FeatureId f, MenuProfile p) {
        if (f == FeatureId.PICTURE_CUSTOM_NEW || f == FeatureId.BOOST || f == FeatureId.LAMP) return null;   // no row
        if (f == FeatureId.PICTURE_MODE || f == FeatureId.PICTURE_ANTI_RBE_MODE || f == FeatureId.PROJECTION_MODE) {
            return null;                                  // a list of its own or radio rows
        }
        if (f == FeatureId.SOUND_OUTPUT) return Kind.OPEN;  // its own page
        if (f == FeatureId.EYE) return Kind.FLIP;
        switch (f.kind) {
            case TOGGLE: return Kind.FLIP;
            case CHOICE: return isSwitch(f, p) ? Kind.FLIP : Kind.BAR;
            case SLIDER: return Kind.BAR;
            case SCREEN: case PAGE: return Kind.OPEN;
            default: return null;                         // ACTION (a reset), INFO, TILE
        }
    }

    private static boolean isSwitch(FeatureId f, MenuProfile p) {
        List<String> o = p.options(f);
        return o.size() == 2 && o.get(0).equals("off") && o.get(1).equals("on");
    }
}
