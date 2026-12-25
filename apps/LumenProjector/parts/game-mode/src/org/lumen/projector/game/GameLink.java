// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

/** One look at the link of the HDMI input on the window ({@link GameHal#link}). Plain Java. */
public final class GameLink {
    /** The picture is up. The vendor writes another EDID with the game mode, which breaks a link that is still in training. */
    public final boolean ready;
    /** 1/100 Hz, 0 without a rate that can be. */
    public final int rateCenti;
    private final String line;

    public GameLink(boolean ready, int rateCenti, String line) {
        this.ready = ready;
        this.rateCenti = rateCenti;
        this.line = line;
    }

    @Override public String toString() { return line; }
}
