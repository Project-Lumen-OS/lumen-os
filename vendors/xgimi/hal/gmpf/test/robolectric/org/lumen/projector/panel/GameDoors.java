// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import java.util.function.IntConsumer;

/** The game menu as it asks the projector, for tests outside its package. */
public final class GameDoors {
    /** The game menu's name of the option of response speed and high frame rate, and of an item. */
    public static final String SPEED = GmModel.SPEED, VRR = GmItem.VRR.token, STYLE = GmItem.PIC.token;
    /** The answer of a write that the vendor did not take or was not sent. */
    public static final int NOTHING = GmModel.BAD;

    private GameDoors() {}

    /** The menu opens on HDMI {@code port}. */
    public static void open(GameMenuIo io, int port) { io.read(port, s -> { }); }

    /** The user sets {@code key}; {@code back} hears what the vendor reads then. */
    public static void set(GameMenuIo io, String key, int value, int port, IntConsumer back) { io.apply(key, value, port, (raw, after) -> back.accept(raw)); }
}
