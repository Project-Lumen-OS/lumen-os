// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.control.ucontrol;

import static com.google.common.truth.Truth.assertWithMessage;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.lumen.control.KeyAction;
import org.lumen.control.RemoteKey;

/** The keys: a scancode of the keypad for the vendor's key service, or an Android key. */
final class UcontrolKeysTest {
    /** Every remote key of a keypad scancode is mapped by each Lumen key layout of that keypad. */
    @Test void everyKeyIsInTheKeyLayout() throws IOException {
        for (String kl : new String[] {"vendors/xgimi/image/keylayout/Vendor_3697_Product_0002.kl"}) {
            Map<Integer, String> keys = layout(kl);
            for (RemoteKey k : RemoteKey.values()) {
                if (k.scancode == RemoteKey.NONE) continue;
                assertWithMessage(kl + " maps " + k + " (" + k.scancode + ")").that(keys.containsKey(k.scancode)).isTrue();
            }
            assertWithMessage(kl + " OK").that(keys.get(RemoteKey.OK.scancode)).isEqualTo("DPAD_CENTER");
            assertWithMessage(kl + " LEFT").that(keys.get(RemoteKey.LEFT.scancode)).isEqualTo("DPAD_LEFT");
            assertWithMessage(kl + " BACK").that(keys.get(RemoteKey.BACK.scancode)).isEqualTo("BACK");
            assertWithMessage(kl + " VOLUME_UP").that(keys.get(RemoteKey.VOLUME_UP.scancode)).isEqualTo("VOLUME_UP");
        }
        assertWithMessage("autofocus has no keypad scancode (279 is past the keypad's 255)").that(RemoteKey.AUTOFOCUS.scancode == RemoteKey.NONE).isTrue();
        assertWithMessage("autofocus is the FOCUS key").that(RemoteKey.AUTOFOCUS.keyCode).isEqualTo(80);
    }

    private static Map<Integer, String> layout(String kl) throws IOException {
        Map<Integer, String> keys = new HashMap<>();
        for (String line : Files.readAllLines(Paths.get(System.getProperty("lumen.root"), kl), StandardCharsets.UTF_8)) {
            String[] w = line.replaceAll("#.*", "").trim().split("\\s+");
            if (w.length >= 3 && w[0].equals("key")) keys.put(Integer.parseInt(w[1]), w[2]);
        }
        return keys;
    }

    /** The command 07 of the serial port presses a key: the vendor types its number + 0x104 into the keypad. Another line in the layout would be another key for a home control system. */
    @Test void theSerialPortPressesTheKeyOfTheStock() throws IOException {
        String[] keys = {"00 STB_POWER", "08 TV_INPUT", "09 DPAD_UP", "0A DPAD_DOWN", "0B DPAD_RIGHT", "0C DPAD_LEFT", "0D DPAD_CENTER", "0E BACK", "0F SETTINGS", "10 HOME", "11 VOLUME_UP", "12 VOLUME_DOWN",
                "13 FOCUS", "14 TV_CONTENTS_MENU", "15 VOLUME_MUTE"};
        Map<Integer, String> keypad = layout("vendors/xgimi/image/keylayout/Vendor_3697_Product_0002.kl");
        for (String key : keys) assertWithMessage("07:" + key).that(keypad.get(0x104 + Integer.parseInt(key.substring(0, 2), 16))).isEqualTo(key.substring(3));
    }

    @Test void theVendorsKeyService() throws IOException {
        assertWithMessage("click").that(UcontrolKeys.message(49, KeyAction.CLICK)).isEqualTo("KEYPRESSES:49");
        assertWithMessage("held down").that(UcontrolKeys.message(253, KeyAction.DOWN)).isEqualTo("KEYSSTATUS:253+1");
        assertWithMessage("released").that(UcontrolKeys.message(253, KeyAction.UP)).isEqualTo("KEYSSTATUS:253+0");
        assertWithMessage("past the keypad").that(UcontrolKeys.message(279, KeyAction.CLICK)).isNull();
        assertWithMessage("last keypad key").that(UcontrolKeys.message(255, KeyAction.CLICK)).isEqualTo("KEYPRESSES:255");
        assertWithMessage("one past the keypad").that(UcontrolKeys.message(256, KeyAction.CLICK)).isNull();
        assertWithMessage("no scancode").that(UcontrolKeys.message(RemoteKey.NONE, KeyAction.CLICK)).isNull();
        try (DatagramSocket daemon = new DatagramSocket(0, InetAddress.getLoopbackAddress())) {
            daemon.setSoTimeout(60_000);
            UcontrolKeys k = new UcontrolKeys(InetAddress.getLoopbackAddress(), daemon.getLocalPort());
            assertWithMessage("press sent").that(k.press(RemoteKey.OK.scancode, KeyAction.CLICK)).isTrue();
            assertWithMessage("past the keypad not sent").that(k.press(279, KeyAction.CLICK)).isFalse();
            DatagramPacket p = new DatagramPacket(new byte[64], 64);
            daemon.receive(p);
            assertWithMessage("daemon got").that(new String(p.getData(), 0, p.getLength(), StandardCharsets.US_ASCII)).isEqualTo("KEYPRESSES:49");
        }
    }
}
