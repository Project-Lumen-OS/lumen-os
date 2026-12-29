// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowSystemProperties;
import org.robolectric.util.ReflectionHelpers;

/** One image serves several codes of the Play 6, and one of them has no battery. */
@RunWith(RobolectricTestRunner.class)
public final class DeviceTest {
    @After public void nobodyKnowsTheProjector() { for (String known : new String[] {"sPlay6", "sBattery"}) ReflectionHelpers.setStaticField(Device.class, known, null); }

    /** What the bootloader and the vendor of a projector say, and the lines of the image. */
    private boolean ours(String code, String platform) throws IOException {
        nobodyKnowsTheProjector();
        for (String line : Files.readAllLines(Path.of(System.getProperty("lumen.root"), "devices/g0058/image/product_prop.txt")))
            if (line.startsWith("ro.lumen.")) ShadowSystemProperties.override(line.substring(0, line.indexOf('=')), line.substring(line.indexOf('=') + 1));
        ShadowSystemProperties.override("ro.boot.xgimi.modelname", code);
        ShadowSystemProperties.override("ro.board.platform", platform);
        return Device.isPlay6();
    }

    @Test public void theImageIsForEveryCodeThatItNamesAndForNoOther() throws IOException {
        for (String code : new String[] {"G0058", "G0066", "G0080"}) assertWithMessage(code).that(ours(code, "mt5889")).isTrue();
        for (String code : new String[] {"G0082", "G005", "G0058 G0066", ""}) assertWithMessage(code).that(ours(code, "mt5889")).isFalse();
        assertThat(ours("G0058", "mt5877")).isFalse();
    }

    /** The lines as the stock has them: the list of the Play 6e has none about a battery. */
    @Test public void theFeatureListOfTheStockSaysWhetherThereIsABattery() {
        String tof = "<feature key=\"support_tof\" value=\"true\"/>\n";
        assertThat(Device.battery(tof + "        <feature key=\"support_battery\" value=\"true\"/>\n")).isTrue();
        assertThat(Device.battery(tof)).isFalse();
        assertThat(Device.battery(tof + "<feature key=\"support_battery\" value=\"false\"/>\n")).isFalse();
        assertWithMessage("a list that nobody could read").that(Device.battery(null)).isTrue();
    }

    @Test public void anotherProjectorHasNoBatteryHere() throws IOException {
        ours("G0082", "mt5889");
        assertThat(Device.hasBattery()).isFalse();
        ours("G0058", "mt5889");
        assertThat(Device.hasBattery()).isTrue();
    }
}
