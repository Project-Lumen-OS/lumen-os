// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertWithMessage;

import org.junit.jupiter.api.Test;
import org.lumen.hdmiports.GameDevice;

/** The picture on the status card: that of the device behind the HDMI port, or the one that the user picked. */
final class GmThemeTest {
    private static void ok(boolean c, String what) {
        assertWithMessage(what).that(c).isTrue();
    }

    private static void eq(Object got, Object want, String what) {
        assertWithMessage(what).that(got).isEqualTo(want);
    }

    /**
     * The menu theme row (stock xhplayer MENU_THEME): values in the stock order, Auto when nothing (or something
     * unknown) is stored, the picture of each value.
     */
    @Test void thePickedPicture() {
        eq(String.join(",", GmTheme.THEMES), "default,switch,ps,xbox,mecha,auto", "stock order: Default, Switch, Play Station, Xbox, Mecha, Auto");
        eq(GmTheme.index(null), GmTheme.THEME_AUTO, "nothing stored: Auto (stock default menu_theme.auto)");
        eq(GmTheme.index("bogus"), GmTheme.THEME_AUTO, "unknown token: Auto");
        for (int i = 0; i < GmTheme.THEMES.length; i++) eq(GmTheme.index(GmTheme.token(i)), i, "token round trip " + i);
        eq(GmTheme.picture(GmTheme.THEME_AUTO, GmTheme.APPLE), GmTheme.APPLE, "Auto keeps the device's own picture");
        eq(GmTheme.picture(GmTheme.THEME_AUTO, GmTheme.PS), GmTheme.PS, "Auto with a PS5: PS");
        eq(GmTheme.picture(GmTheme.THEME_PS, GmTheme.XBOX), GmTheme.PS, "PlayStation picked on an Xbox: PS");
        eq(GmTheme.picture(GmTheme.THEME_XBOX, GmTheme.COMPUTER), GmTheme.XBOX, "Xbox picked: Xbox");
        eq(GmTheme.picture(GmTheme.THEME_SWITCH, GmTheme.PS), GmTheme.SWITCH, "Switch picked: Switch");
        eq(GmTheme.picture(GmTheme.THEME_DEFAULT, GmTheme.PS), GmTheme.PLACEHOLDER, "Default: placeholder until its art");
        eq(GmTheme.picture(GmTheme.THEME_MECHA, GmTheme.PS), GmTheme.PLACEHOLDER, "Mecha: placeholder until its art");
        ok(GmTheme.isConsole(GmTheme.PLACEHOLDER), "the placeholder has a controller");
    }

    @Test void thePictureOfADevice() {
        eq(GmTheme.theme("PlayStation 5", 0, true, false), GmTheme.PS, "PlayStation 5");
        eq(GmTheme.theme("PS5", 0, true, false), GmTheme.PS, "PS5");
        eq(GmTheme.theme("PS4 Pro", 0, true, false), GmTheme.PS, "PS4");
        eq(GmTheme.theme("Xbox Series X", 0, true, false), GmTheme.XBOX, "Xbox");
        eq(GmTheme.theme("XBOX ONE", 0, true, false), GmTheme.XBOX, "XBOX upper case");
        eq(GmTheme.theme("Nintendo Switch", 0, true, false), GmTheme.SWITCH, "Switch");
        eq(GmTheme.theme("Switch", 0, true, false), GmTheme.SWITCH, "Switch alone");
        eq(GmTheme.theme("NINTENDO", 0, true, false), GmTheme.SWITCH, "Nintendo");
        eq(GmTheme.theme("", GameDevice.VENDOR_SONY, true, false), GmTheme.PS, "nameless Sony playback = PS5");
        eq(GmTheme.theme("", GameDevice.VENDOR_SONY, false, false), GmTheme.COMPUTER, "nameless Sony non-playback");
        eq(GmTheme.theme("BDP-S6700", GameDevice.VENDOR_SONY, true, false), GmTheme.COMPUTER, "named Sony Blu-ray is no console");
        eq(GmTheme.theme("MacBook Pro", 0, true, false), GmTheme.APPLE, "MacBook = Apple icon");
        eq(GmTheme.theme("Guest's Mac", 0, true, false), GmTheme.APPLE, "Mac as a word");
        eq(GmTheme.theme("iMac", 0, true, false), GmTheme.APPLE, "iMac");
        eq(GmTheme.theme("Mac mini", 0, true, false), GmTheme.APPLE, "Mac mini");
        eq(GmTheme.theme("Apple TV", 0, true, false), GmTheme.APPLE, "Apple");
        eq(GmTheme.theme("Machine", 0, true, false), GmTheme.COMPUTER, "Mac only as a word");
        eq(GmTheme.theme("Windows PC", 0, true, false), GmTheme.WINDOWS, "Windows");
        eq(GmTheme.theme("GAMING PC", 0, true, false), GmTheme.WINDOWS, "PC as a word");
        eq(GmTheme.theme("Microsoft Surface", 0, true, false), GmTheme.WINDOWS, "Microsoft");
        eq(GmTheme.theme("Xbox Microsoft", 0, true, false), GmTheme.XBOX, "Xbox before Microsoft");
        eq(GmTheme.theme("Topcon", 0, true, false), GmTheme.COMPUTER, "pc only as a word");
        eq(GmTheme.theme("Chromecast", 0, true, false), GmTheme.COMPUTER, "other source = laptop icon");
        eq(GmTheme.theme(null, 0, false, false), GmTheme.COMPUTER, "no CEC = laptop icon");
        // the framework's placeholder names are no names (PS5 on the Play 6: Playback_1 first, vendor 0xFFFFFF)
        eq(GmTheme.theme("Playback_1", GameDevice.VENDOR_SONY, true, false), GmTheme.PS, "Sony playback with the placeholder = PS5");
        eq(GmTheme.theme("Playback_1", 0xFFFFFF, true, false), GmTheme.COMPUTER, "placeholder, unknown vendor, no hint");
        eq(GmTheme.theme("Playback_1", 0xFFFFFF, true, true), GmTheme.PAD, "placeholder, unknown vendor, ALLM = pad");
        eq(GmTheme.theme("", 0x0050F2, true, false), GmTheme.XBOX, "nameless Microsoft block = Xbox");
        eq(GmTheme.theme(null, 0x0009BF, true, false), GmTheme.SWITCH, "nameless Nintendo block = Switch");
        eq(GmTheme.theme("Surface Hub", 0x0050F2, true, false), GmTheme.COMPUTER, "a named Microsoft device is no Xbox");
        eq(GmTheme.theme(null, 0, false, true), GmTheme.PAD, "no CEC but a console hint = generic pad");
        eq(GmTheme.theme("MacBook Pro", 0, false, true), GmTheme.APPLE, "a Mac never gets a pad, hint or not");
        eq(GmTheme.theme("Windows PC", 0, false, true), GmTheme.WINDOWS, "a PC never gets a pad, hint or not");
        eq(GmTheme.theme("Steam Deck", 0, true, false), GmTheme.PAD, "a console without a controller of its own = pad");
        eq(GmTheme.theme("Retro box", 0, true, true), GmTheme.PAD, "unknown named device with ALLM = pad");
        eq(GmTheme.theme(new GmTheme.Source("PS5", 0, true), false), GmTheme.PS, "Source overload");
        eq(GmTheme.theme((GmTheme.Source) null, true), GmTheme.PAD, "no source, hint");
        ok(GmTheme.isConsole(GmTheme.PAD), "the generic pad turns");
        eq(String.join(",", GmTheme.CONSOLES), "ps,xbox,switch,pad", "themes with a controller");
        eq(GmTheme.shownName(new GmTheme.Source("Playback_1", GameDevice.VENDOR_SONY, true)), "PlayStation", "brand word, never the placeholder");
        eq(GmTheme.shownName(new GmTheme.Source("PlayStation 5", 0, true)), "PlayStation 5", "own name first");
        eq(GmTheme.shownName(GmTheme.Source.NONE), null, "no name: the port");
        eq(GmTheme.shownName(new GmTheme.Source("Playback_1", 0, true)), null, "placeholder of an unknown maker: the port");
        ok(new GmTheme.Source("A", 1, true).same(new GmTheme.Source(" A ", 1, true)), "same source");
        ok(!new GmTheme.Source("A", 1, true).same(new GmTheme.Source("A", 2, true)), "vendor differs");
        eq(GmTheme.glow(GmTheme.PS), 0xFF4C7DFF, "PS glow");
        eq(GmTheme.glow(GmTheme.XBOX), 0xFF3FBF5B, "Xbox glow");
        eq(GmTheme.glow(GmTheme.SWITCH), 0xFFFF5A51, "Switch glow");
        eq(GmTheme.glow(GmTheme.COMPUTER), 0xFF3B78E7, "computer glow = accent");
        ok(GmTheme.isConsole(GmTheme.PS) && GmTheme.isConsole(GmTheme.XBOX) && GmTheme.isConsole(GmTheme.SWITCH),
                "consoles show a controller");
        for (String c : new String[] {GmTheme.APPLE, GmTheme.WINDOWS, GmTheme.COMPUTER})
            ok(!GmTheme.isConsole(c), "no gamepad for a computer: " + c);
        ok(GmTheme.isKnownComputer(GmTheme.APPLE) && GmTheme.isKnownComputer(GmTheme.WINDOWS)
                && !GmTheme.isKnownComputer(GmTheme.COMPUTER) && !GmTheme.isKnownComputer(GmTheme.PS), "known computers");
    }
}
