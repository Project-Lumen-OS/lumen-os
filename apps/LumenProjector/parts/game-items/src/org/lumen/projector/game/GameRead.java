// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/** One read of what the game menu shows. What did not answer, or not with a value of this projector, is not there. */
public final class GameRead {
    public boolean running;
    /** Of the HDMI picture; 0 without a plausible one. */
    public int width, height, rateCenti;
    /** getHdrType, -1 without an answer. */
    public int hdr = -1;
    /** The source asks for the game mode; null: not read here. */
    public Boolean allm;
    final Map<GameItem, Integer> raw = new EnumMap<>(GameItem.class);
    /** The items that take no write in this boot any more: a read-back has disagreed. */
    public final Set<GameItem> closed = EnumSet.noneOf(GameItem.class);

    /** The vendor's own value, null without one. */
    public Integer raw(GameItem i) { return raw.get(i); }

    /** The value as the item has it ({@link GameSteps#plain}), null without one. */
    public Integer value(GameItem i) {
        Integer v = raw.get(i);
        return v == null ? null : GameSteps.plain(i, v);
    }
}
