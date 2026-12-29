// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.voice;

import org.lumen.menu.FeatureId;
import org.lumen.menu.FeatureStore;
import org.lumen.menu.MenuState;
import org.lumen.menu.RowForm;

import java.util.List;

/**
 * Which value of the menu a command means on this projector, by the rows, ranges and options that it has. The write goes through
 * {@link FeatureStore}, with the checks of the menu. Plain Java.
 */
final class MenuOrders {
    /** The values that a command about "more" or "on" is reckoned from are not older. */
    static final long FRESH_MS = 2_000;

    private MenuOrders() {}

    /** The row that {@code c} changes, null for a command about something else. */
    static FeatureId row(Commands.Cmd c) {
        return switch (c.kind) {
            case LIGHT_UP, LIGHT_DOWN, LIGHT_SET -> FeatureId.LAMP;
            case EYE_ON -> FeatureId.EYE;
            case CHOICE -> c.row;
            default -> null;
        };
    }

    /** The value of {@link #row} that {@code c} asks for; null: this projector has none like it, or its present value is not known. */
    static String value(Commands.Cmd c, FeatureStore store) {
        FeatureId row = row(c);
        MenuState now = store.now();
        if (row != FeatureId.LAMP) {
            List<String> own = now == null ? null : now.options(row);
            List<String> options = own != null ? own : store.profile().options(row);
            return c.kind == CommandKind.EYE_ON ? protection(options, now == null ? null : now.get(row)) : first(c.values, options);
        }
        int min = store.profile().number(row, "min", 1), max = store.profile().number(row, "max", 10);
        Integer top = now == null ? null : now.top(row), at = now == null ? null : now.number(row);
        Integer level = level(c, min, max, top == null ? max : Math.min(max, top), at);
        return level == null ? null : Integer.toString(level);
    }

    /** The level of a light that goes from {@code min} to {@code max}, now only to {@code top}, and stands {@code at}; null when that is not known and needed. */
    private static Integer level(Commands.Cmd c, int min, int max, int top, Integer at) {
        if (c.kind == CommandKind.LIGHT_SET) {
            boolean part = Commands.PERCENT.equals(c.arg) || c.n > max;     // "brightness 70" on a light with ten levels
            return within(part ? Math.round(max * c.n / 100f) : c.n, min, top);
        }
        return at == null ? null : (Integer) within(at + (c.kind == CommandKind.LIGHT_UP ? c.n : -c.n), min, top);
    }

    private static int within(int level, int min, int max) { return Math.max(min, Math.min(max, level)); }

    private static String first(List<String> meant, List<String> options) {
        for (String m : meant) if (options.contains(m)) return m;
        return null;
    }

    /** What "on" is for the eye protection: a mode that runs already stays as it is, for another one could protect less. */
    private static String protection(List<String> options, String now) {
        if (now == null || !RowForm.OFF.equals(now)) return now;
        for (String o : options) if (!RowForm.OFF.equals(o)) return o;
        return null;
    }
}
