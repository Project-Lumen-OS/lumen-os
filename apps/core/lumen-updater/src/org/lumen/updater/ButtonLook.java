// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.updater;

/**
 * One focus language for every button of the update screens (2026-11-30: the filled blue main button looked
 * focused while the focus sat on the white Cancel next to it, and OK pressed Cancel). Pure Java, host tested
 * (ButtonLookTest).
 *
 * <p>Only the focused button is filled: the theme's focus fill (near white on the dark theme, the ink on Песок) with
 * the text on it, grown to {@code Theme.Focus.BUTTON} with a shadow. At rest the main button is a quiet accent outline
 * with accent text, every other button a quiet pill. The main button comes first and takes the focus when a screen
 * opens; a destructive one (Cancel the update, Cancel during an install) never does.
 */
final class ButtonLook {
    private ButtonLook() {}

    /** What a button does: the main action of its screen, any other, or one that throws work away. */
    enum Role { PRIMARY, SECONDARY, DESTRUCTIVE }

    /** The fill: none (the outline shows), the quiet pill, the focus fill. */
    static final int FILL_NONE = 0, FILL_PILL = 1, FILL_FOCUS = 2;
    /** The text: the theme's ink, the accent, the text on the focus fill. */
    static final int TEXT_INK = 0, TEXT_ACCENT = 1, TEXT_ON_FOCUS = 2;

    static int fill(Role r, boolean focused) {
        if (focused) return FILL_FOCUS;
        return r == Role.PRIMARY ? FILL_NONE : FILL_PILL;
    }

    /** The accent outline: only the main button at rest. */
    static boolean outline(Role r, boolean focused) {
        return !focused && r == Role.PRIMARY;
    }

    static int text(Role r, boolean focused) {
        if (focused) return TEXT_ON_FOCUS;
        return r == Role.PRIMARY ? TEXT_ACCENT : TEXT_INK;
    }

    /** A focused button grows (Theme.Focus.BUTTON) and casts a shadow; at rest it lies flat. */
    static boolean lifted(boolean focused) {
        return focused;
    }

    /**
     * The button that takes the focus when a screen opens: the first main button, else the first that is not
     * destructive; -1 when every button is destructive (then no button is focused).
     */
    static int defaultFocus(Role... roles) {
        for (int i = 0; i < roles.length; i++) if (roles[i] == Role.PRIMARY) return i;
        for (int i = 0; i < roles.length; i++) if (roles[i] == Role.SECONDARY) return i;
        return -1;
    }
}
