// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.core;

import java.util.Map;

import org.lumen.moduleapi.CoreProtocol;

/**
 * Picture HUD from before it became a Store module (picture-hud in lumen-modules): the projector app had it as a row of the
 * menu and kept its switch in its preferences {@link #OLD_PREFS}. Core hands the switch over once, at its start and
 * before the first module scan, as the value of the module's own row: whoever had the HUD on has it on as soon as the
 * module is installed, for everybody else the module's default (off) counts. Plain Java: LumenCore hands over the
 * preferences.
 */
public final class HudHandover {
    /** The module and its switch (assets/lumen_module/rows.tsv). */
    static final String MODULE = "org.lumen.module.picturehud", ROW = "picture_hud";
    /** The old row's preferences (device protected) and its key. */
    public static final String OLD_PREFS = "lumen_picture_hud";
    static final String OLD_ON = "on";

    private HudHandover() {}

    /**
     * Moves {@code old} (the old preferences) into {@code store}. Returns true when the old file held anything: the
     * caller then clears it, so the hand-over runs once and never against a later choice of the user.
     */
    public static boolean move(Map<String, ?> old, ModuleSettings.Store store) {
        if (old == null || old.isEmpty()) return false;
        String row = CoreProtocol.rowKey(ROW);
        if (Boolean.TRUE.equals(old.get(OLD_ON)) && !store.all(MODULE).containsKey(row)) store.put(MODULE, row, "on");
        return true;
    }
}
