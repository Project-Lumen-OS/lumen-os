// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import java.util.Locale;

import org.lumen.hdmiports.GameDevice;

/**
 * Which picture stands on the status card: that of the device behind the HDMI port, or the one of the menu theme that the user picked
 * for the port. Plain Java.
 */
final class GmTheme {
    private GmTheme() {}

    static final String PS = "ps", XBOX = "xbox", SWITCH = "switch";
    /**
     * A console without a controller of its own (Steam Deck), and one that does not say which it is while it asks for game mode
     * itself (ALLM) or the user marked the input as a console: the generic gamepad (the same licensed paxillop pad as
     * Xbox, graphite, no letters).
     */
    static final String PAD = "pad";
    /** Computers: no gamepad, a flat monochrome icon with a soft glow and no turntable. */
    static final String APPLE = "apple", WINDOWS = "windows", COMPUTER = "computer";
    /** Every theme with a controller, a model in assets/gm3d and a still picture in assets/gamemenu. */
    static final String[] CONSOLES = {PS, XBOX, SWITCH, PAD};

    /**
     * What the HDMI-CEC device list says about the device behind the port (HdmiDeviceInfo of the first source device
     * on that port). The PS5 first shows up as "Playback_1" with an unknown vendor, then about a second later as
     * Sony 0x080046 "PlayStation 5": read it again while the menu is
     * open instead of keeping the first answer.
     */
    static final class Source {
        static final Source NONE = new Source(null, 0, false);
        final String name;
        final int vendor;
        final boolean playback;

        Source(String name, int vendor, boolean playback) {
            this.name = name == null ? null : name.trim();
            this.vendor = vendor;
            this.playback = playback;
        }

        boolean same(Source o) {
            return o != null && vendor == o.vendor && playback == o.playback
                    && (name == null ? o.name == null : name.equals(o.name));
        }

        @Override public String toString() {
            return "'" + name + "' vendor=0x" + Integer.toHexString(vendor) + (playback ? " playback" : "");
        }
    }

    /** {@link #theme(String, int, boolean, boolean)} without a console hint. */
    static String theme(String cecName, int vendorId, boolean playback) {
        return theme(cecName, vendorId, playback, false);
    }

    static String theme(Source s, boolean consoleHint) {
        Source x = s == null ? Source.NONE : s;
        return theme(x.name, x.vendor, x.playback, consoleHint);
    }

    /**
     * Picture for the device behind the HDMI port. Consoles (lumen-hdmiports GameDevice, the one rule of every Lumen app)
     * get their licensed controller.
     * a computer never gets a gamepad: a Mac (name says Mac, MacBook, iMac or Apple) the Apple icon,
     * a Windows PC (Windows, Microsoft, PC as a word) the Windows icon. A device that names nothing known gets the
     * generic gamepad when {@code consoleHint} (it asks for game mode itself with ALLM, or the user marked the input
     * as a console: computers do neither), else the plain laptop icon.
     */
    static String theme(String cecName, int vendorId, boolean playback, boolean consoleHint) {
        GameDevice.Brand console = GameDevice.brand(cecName, vendorId, playback);
        if (console != null) {
            switch (console) {
                case PLAYSTATION: return PS;
                case XBOX: return XBOX;
                case NINTENDO: return SWITCH;
                default: return PAD;
            }
        }
        String real = GameDevice.realName(cecName);
        String n = real == null ? "" : real.toLowerCase(Locale.ROOT);
        if (n.contains("apple") || n.contains("macbook") || n.contains("imac") || n.matches(".*\\bmac\\b.*")
                || n.contains("mac mini") || n.contains("mac studio") || n.contains("mac pro")) return APPLE;
        if (n.contains("windows") || n.contains("microsoft") || n.matches(".*\\bpc\\b.*")) return WINDOWS;
        return consoleHint ? PAD : COMPUTER;
    }

    /**
     * Name on the status card: the device's own name; a console found by its vendor alone gets the plain brand word;
     * null otherwise (the card shows the port). Never the framework's placeholder.
     */
    static String shownName(Source s) {
        String real = GameDevice.realName(s.name);
        if (real != null) return real;
        GameDevice.Brand console = GameDevice.brand(s.name, s.vendor, s.playback);
        return console == null ? null : console.label;
    }

    /** Glow behind the picture (computers: a soft neutral glow). */
    static int glow(String theme) {
        switch (theme) {
            case PS: return 0xFF4C7DFF;        // theme: the colour of a maker
            case XBOX: return 0xFF3FBF5B;        // theme: the colour of a maker
            case SWITCH: return 0xFFFF5A51;        // theme: the colour of a maker
            case APPLE: return 0xFFB9C3D6;        // theme: the colour of a maker
            case WINDOWS: return 0xFF2D8CFF;        // theme: the colour of a maker
            default: return 0xFF3B78E7;        // theme: any other device, beside those of the makers
        }
    }

    /**
     * Theme values in the stock list order (xhplayer BaseConfigKt.MENU_THEME: Default, Switch, Play Station, Xbox,
     * Mecha, Auto); stored per HDMI port by these tokens (stock GameMenuUtils menuTheme_<hdmi name>, Auto when unset).
     */
    static final String[] THEMES = {"default", "switch", "ps", "xbox", "mecha", "auto"};
    static final int THEME_DEFAULT = 0, THEME_SWITCH = 1, THEME_PS = 2, THEME_XBOX = 3, THEME_MECHA = 4, THEME_AUTO = 5;
    /**
     * Themes with our own art. Default and Mecha wait for the pick of their art: hidden from the
     * list until then, and a stored value of theirs shows the PLACEHOLDER picture below.
     */
    static final boolean[] DRAWN = {false, true, true, true, false, true};
    /** PLACEHOLDER picture of Default and Mecha until their own art lands: the generic pad. */
    static final String PLACEHOLDER = PAD;

    /** Menu value of a stored token: Auto for none or an unknown token. */
    static int index(String token) {
        for (int i = 0; i < THEMES.length; i++) if (THEMES[i].equals(token)) return i;
        return THEME_AUTO;
    }

    static String token(int v) {
        if (v < 0 || v >= THEMES.length) throw new IllegalArgumentException("theme " + v);
        return THEMES[v];
    }

    /**
     * The card's picture for menu theme {@code v}: Auto keeps {@code auto} (the device's own picture, {@link #theme});
     * a console theme its controller; Default and Mecha the placeholder until their art lands.
     */
    static String picture(int v, String auto) {
        switch (v) {
            case THEME_SWITCH: return SWITCH;
            case THEME_PS: return PS;
            case THEME_XBOX: return XBOX;
            case THEME_DEFAULT: case THEME_MECHA: return PLACEHOLDER;
            default: return auto;
        }
    }

    /** A console: its controller turns, then sways. Computers show a still icon. */
    static boolean isConsole(String theme) {
        return PS.equals(theme) || XBOX.equals(theme) || SWITCH.equals(theme) || PAD.equals(theme);
    }

    /** A known computer (Mac or Windows): the status line says "computer". */
    static boolean isKnownComputer(String theme) { return APPLE.equals(theme) || WINDOWS.equals(theme); }

    /** The still picture of a console among the assets. */
    static String picturePath(String theme) { return "gamemenu/" + theme + ".webp"; }
}
