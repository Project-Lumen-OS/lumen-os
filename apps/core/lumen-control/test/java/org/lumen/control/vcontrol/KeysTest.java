// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.control.vcontrol;

import static org.lumen.control.vcontrol.Say.eq;
import static org.lumen.control.vcontrol.Say.yes;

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
import org.lumen.control.ucontrol.UcontrolKeys;

/** The keys of the phone: a scancode of the keypad for the vendor's key service, or an Android key. */
final class KeysTest {
    /** Every remote key of a keypad scancode is mapped by each Lumen key layout of that keypad. */
    @Test void everyKeyIsInTheKeyLayout() throws IOException {
        for (String kl : new String[] {"vendors/xgimi/image/keylayout/Vendor_3697_Product_0002.kl"}) {
            Map<Integer, String> keys = layout(kl);
            for (RemoteKey k : RemoteKey.values()) {
                if (k.scancode == RemoteKey.NONE) continue;
                yes(kl + " maps " + k + " (" + k.scancode + ")", keys.containsKey(k.scancode));
            }
            eq(kl + " OK", "DPAD_CENTER", keys.get(RemoteKey.OK.scancode));
            eq(kl + " LEFT", "DPAD_LEFT", keys.get(RemoteKey.LEFT.scancode));
            eq(kl + " BACK", "BACK", keys.get(RemoteKey.BACK.scancode));
            eq(kl + " VOLUME_UP", "VOLUME_UP", keys.get(RemoteKey.VOLUME_UP.scancode));
        }
        yes("autofocus has no keypad scancode (279 is past the keypad's 255)", RemoteKey.AUTOFOCUS.scancode == RemoteKey.NONE);
        eq("autofocus is the FOCUS key", 80, RemoteKey.AUTOFOCUS.keyCode);
    }

    private static Map<Integer, String> layout(String kl) throws IOException {
        Map<Integer, String> keys = new HashMap<>();
        for (String line : Files.readAllLines(Paths.get(System.getProperty("lumen.gsi"), kl), StandardCharsets.UTF_8)) {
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
        for (String key : keys) eq("07:" + key, key.substring(3), keypad.get(0x104 + Integer.parseInt(key.substring(0, 2), 16)));
    }

    @Test void theVendorsKeyService() throws IOException {
        eq("click", "KEYPRESSES:49", UcontrolKeys.message(49, KeyAction.CLICK));
        eq("held down", "KEYSSTATUS:253+1", UcontrolKeys.message(253, KeyAction.DOWN));
        eq("released", "KEYSSTATUS:253+0", UcontrolKeys.message(253, KeyAction.UP));
        eq("past the keypad", null, UcontrolKeys.message(279, KeyAction.CLICK));
        eq("last keypad key", "KEYPRESSES:255", UcontrolKeys.message(255, KeyAction.CLICK));
        eq("one past the keypad", null, UcontrolKeys.message(256, KeyAction.CLICK));
        eq("no scancode", null, UcontrolKeys.message(RemoteKey.NONE, KeyAction.CLICK));
        try (DatagramSocket daemon = new DatagramSocket(0, InetAddress.getLoopbackAddress())) {
            daemon.setSoTimeout(60_000);
            UcontrolKeys k = new UcontrolKeys(InetAddress.getLoopbackAddress(), daemon.getLocalPort());
            yes("press sent", k.press(RemoteKey.OK.scancode, KeyAction.CLICK));
            yes("past the keypad not sent", !k.press(279, KeyAction.CLICK));
            DatagramPacket p = new DatagramPacket(new byte[64], 64);
            daemon.receive(p);
            eq("daemon got", "KEYPRESSES:49", new String(p.getData(), 0, p.getLength(), StandardCharsets.US_ASCII));
        }
    }
}
