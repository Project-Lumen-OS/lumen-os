// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.audio;

import static com.google.common.truth.Truth.assertWithMessage;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/**
 * The other half of StockVolume lies in the images: as on stock the chip sets the level of Bluetooth headphones, so Android must
 * not hand the volume to them (AVRCP absolute volume), unless the user turned the stock switch on. With both at work, or with
 * neither, headphones play at full level or hardly at all.
 */
final class BluetoothVolumeOfTheImagesTest {
    private static final File TREE = new File(System.getProperty("lumen.gsi"));
    private static final String PROP = "persist.bluetooth.disableabsvol";

    private static String read(String path) throws Exception {
        return new String(Files.readAllBytes(new File(TREE, path).toPath()), StandardCharsets.UTF_8);
    }

    /** What init leaves in the property at early-boot, with or without the user's switch. */
    private static String afterEarlyBoot(String rc, boolean switchedOn) {
        String value = null;
        boolean runs = false;
        for (String line : rc.split("\n")) {
            String s = line.trim();
            if (s.startsWith("on ")) {
                runs = s.equals("on early-boot") || switchedOn && s.equals("on early-boot && property:persist.lumen.bt_absvol=1");
            } else if (runs && s.startsWith("setprop " + PROP + " ")) {
                value = s.substring(s.lastIndexOf(' ') + 1);
            }
        }
        return value;
    }

    @Test
    void theInitFilesObeyTheUsersSwitch() throws Exception {
        for (String rc : List.of("vendors/xgimi/image/always_on.rc", "devices/g0058/image/lumen_bt_roles.rc", "devices/g0130/image/lumen_bt.rc")) {
            assertWithMessage(rc + ", as stock").that(afterEarlyBoot(read(rc), false)).isEqualTo("true");
            assertWithMessage(rc + ", switched on").that(afterEarlyBoot(read(rc), true)).isEqualTo("false");
        }
    }

    @Test
    void thePropertiesOfTheX50Line() throws Exception {
        for (String p : List.of("devices/g0111/image/x50_prop.txt", "devices/g0111/image/x50_prop_pub.txt", "devices/g0111/image/x50max_prop_pub.txt",
                "devices/h0061/image/h0061_prop_pub.txt", "devices/h0062/image/h0062_prop_pub.txt", "devices/h0063/image/h0063_prop_pub.txt")) {
            Matcher m = Pattern.compile("(?m)^\\+?" + Pattern.quote(PROP) + "=(.*)$").matcher(read(p));
            String last = null;
            while (m.find()) last = m.group(1);
            assertWithMessage(p).that(last).isEqualTo("true");
        }
    }
}
