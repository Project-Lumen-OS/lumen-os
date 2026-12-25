// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.game;

/** What the CEC list of Android says stands behind an HDMI input ({@link GamePeers} reads it). Plain Java. */
public final class GamePeer {
    /** The list did not answer, or a device has neither a name nor a maker yet. */
    public static final GamePeer UNKNOWN = new GamePeer(null, null, null, "", "not known");
    /** No console, with the devices that are there for the log. */
    public static GamePeer none(String devices) { return new GamePeer(false, null, null, "", "no console among " + devices); }

    /** A console; {@code name} is its own CEC name, null while only the maker's number says console. */
    public static GamePeer console(String name, String label, String key, String line) { return new GamePeer(true, name, label, key, line); }

    /** Null: not known. */
    public final Boolean console;
    public final String name;
    /** What to call it: its own name, else the brand. */
    public final String label;
    /** The same for as long as this console stays on its input under this name. */
    public final String key;
    private final String line;

    private GamePeer(Boolean console, String name, String label, String key, String line) {
        this.console = console;
        this.name = name;
        this.label = label;
        this.key = key;
        this.line = line;
    }

    public boolean isConsole() { return Boolean.TRUE.equals(console); }

    @Override public String toString() { return line; }
}
