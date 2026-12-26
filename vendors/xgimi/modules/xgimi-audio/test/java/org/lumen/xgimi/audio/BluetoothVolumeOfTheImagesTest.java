// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.xgimi.audio;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/**
 * The other half of StockVolume lies in the images: as on stock the chip sets the level of Bluetooth headphones, so Android must
 * not hand the volume to them (AVRCP absolute volume), unless the user turned the stock switch on. With both at work, or with
 * neither, headphones play at full level or hardly at all.
 */
final class BluetoothVolumeOfTheImagesTest {
    private static final File TREE = new File(System.getProperty("lumen.root"));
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

    private static final String RC = "vendors/xgimi/image/bt_volume.rc";

    @Test
    void theInitFileObeysTheUsersSwitch() throws Exception {
        assertWithMessage("as stock").that(afterEarlyBoot(read(RC), false)).isEqualTo("true");
        assertWithMessage("switched on").that(afterEarlyBoot(read(RC), true)).isEqualTo("false");
    }

    /** The images with an init file about Bluetooth have those lines in it. */
    @Test
    void theInitFilesOfTheImagesHaveIt() throws Exception {
        Set<String> found = new TreeSet<>();
        for (File plan : new File(TREE, "image-plan/layer/plans").listFiles()) {
            for (String row : read("image-plan/layer/plans/" + plan.getName()).split("\n")) {
                String[] cells = row.split("\t");
                if (cells.length < 4) continue;
                if (cells[3].equals(RC)) found.add(cells[2]);
                if (cells[2].equals("etc/init/lumen_always_on.rc") || cells[2].equals("etc/init/lumen_bt_roles.rc")) {
                    assertWithMessage(plan.getName() + ": " + cells[2]).that(read("image-plan/layer/plans/" + plan.getName())).contains("append\t-\t" + cells[2] + "\t" + RC + "\t");
                }
            }
        }
        assertThat(found).containsExactly("etc/init/lumen_always_on.rc", "etc/init/lumen_bt.rc", "etc/init/lumen_bt_roles.rc");
    }

    /** The init file decides at every start. A line in the properties of an image could only say something else, and would not count. */
    @Test
    void noPropertyFileOfAnImageSaysItToo() throws Exception {
        Set<String> files = new TreeSet<>();
        for (File plan : new File(TREE, "image-plan/layer/plans").listFiles()) {
            for (String row : read("image-plan/layer/plans/" + plan.getName()).split("\n")) {
                if (!row.startsWith("edit\tprops-")) continue;
                for (String file : row.split("\t")[3].split(",")) {
                    if (file.matches("(devices/|vendors/xgimi/lines/).*_prop\\.txt")) files.add(file);
                }
            }
        }
        assertThat(files).contains("vendors/xgimi/lines/x50/image/x50_prop.txt");
        for (String file : files) {
            assertWithMessage(file).that(read(file).lines().filter(line -> line.matches("[+-]?" + Pattern.quote(PROP) + "(=.*)?")).toList()).isEmpty();
        }
    }
}
