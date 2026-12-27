// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmiports;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Is an HDMI-CEC device a game console, and which one: the one rule of every Lumen app (the game mode of the projector
 * app, the game menu's picture, the names and icons of the inputs). Plain Java; {@link GameDevices} asks it about the
 * framework's device list.
 *
 * <h3>By name</h3> The stock HDMI player keeps a list of game devices (xhplayer res/values/arrays.xml game_devices:
 * playstation, xbox, switch, steam deck) and looks for each of them anywhere in the device's CEC name, in any case.
 * Lumen adds "nintendo" and PS2 to PS9 as a word.
 *
 * <h3>By vendor id</h3> Only for a device without a name of its own: a maker sells more than consoles (Sony: Blu-ray
 * players, receivers), and those say what they are. Sony counts as a playback device only.
 */
public final class GameDevice {
    /** A console family. {@link #label} is its brand name, never translated. */
    public enum Brand {
        PLAYSTATION("PlayStation"), XBOX("Xbox"), NINTENDO("Nintendo Switch"), STEAM_DECK("Steam Deck");

        public final String label;

        Brand(String label) { this.label = label; }
    }

    /** The CEC vendor id of Sony; a PlayStation 5 sends it. */
    public static final int VENDOR_SONY = 0x080046;
    /** Blocks of the IEEE registry (a CEC vendor id is the maker's own block). */
    private static final int[] VENDORS_MICROSOFT = {0x0050F2, 0x000D3A, 0x002248, 0x7C1E52, 0x985FD3};
    private static final int[] VENDORS_NINTENDO = {0x0009BF, 0x0017AB, 0x001F32};

    private static final Pattern PS_NUMBER = Pattern.compile("\\bps[2-9]\\b");
    /** What the framework calls a device before its own name arrives, or for good when it never sends one. */
    private static final Pattern PLACEHOLDER = Pattern.compile(
            "(?i)(tv|audio|audio ?system|secondary_tv|free ?use|unknown|(playback|recorder|tuner|audio|backup|reserved)[_ ]\\d+)");

    private GameDevice() {}

    /** The device's own CEC name, trimmed; null when it is empty or still the framework's ("Playback_1"). */
    public static String realName(String cecName) {
        if (cecName == null) return null;
        String n = cecName.trim();
        return n.isEmpty() || PLACEHOLDER.matcher(n).matches() ? null : n;
    }

    /** The device types of HDMI-CEC that play something: recorder 1, tuner 3, playback 4 (HdmiDeviceInfo). */
    public static boolean plays(int type) { return type == 1 || type == 3 || type == 4; }

    /** The console family of a CEC device; null when it is no console. {@code playback}: its CEC device type. */
    public static Brand brand(String cecName, int vendorId, boolean playback) {
        String name = realName(cecName);
        return name != null ? byName(name.toLowerCase(Locale.ROOT)) : byVendor(vendorId, playback);
    }

    private static Brand byName(String n) {
        if (n.contains("playstation") || PS_NUMBER.matcher(n).find()) return Brand.PLAYSTATION;
        if (n.contains("xbox")) return Brand.XBOX;
        if (n.contains("nintendo") || n.contains("switch")) return Brand.NINTENDO;
        return n.contains("steam deck") ? Brand.STEAM_DECK : null;
    }

    private static Brand byVendor(int vendorId, boolean playback) {
        if (vendorId == VENDOR_SONY) return playback ? Brand.PLAYSTATION : null;
        if (in(vendorId, VENDORS_MICROSOFT)) return Brand.XBOX;
        return in(vendorId, VENDORS_NINTENDO) ? Brand.NINTENDO : null;
    }

    private static boolean in(int v, int[] list) {
        for (int x : list) if (x == v) return true;
        return false;
    }
}
