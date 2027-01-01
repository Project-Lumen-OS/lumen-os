// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.rf3d;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

/** The name by which init can bring the vendor's Bluetooth back is known for certain, or nothing is taken. */
class InitServicesTest {
    private static final String STOCK = "service vendor.bluetooth-default /vendor/bin/hw/android.hardware.bluetooth-service.default\n    class hal\n    user bluetooth\n",
            MEDIATEK = "# service vendor.old /vendor/bin/hw/android.hardware.bluetooth-service.old\nservice mtkbt /vendor/bin/hw/vendor.mediatek.bluetooth-service\n    class hal\n",
            AUDIO = "service vendor.bt-audio /vendor/bin/hw/android.hardware.bluetooth.audio-service\n    class hal\n", OTHER = "on boot\n    start vendor.bluetooth-default\nservice lights /vendor/bin/hw/lights-service\n";

    private static String found(Set<String> running, String... files) {
        return InitServices.bluetooth(List.of(files), key -> key.startsWith("init.svc.") && running.contains(key.substring(9)) ? "running" : "");
    }

    @Test void theOneThatRuns() {
        assertThat(found(Set.of("vendor.bluetooth-default", "vendor.bt-audio", "lights"), OTHER, AUDIO, STOCK)).isEqualTo("vendor.bluetooth-default");
        assertThat(found(Set.of("mtkbt"), STOCK, MEDIATEK)).isEqualTo("mtkbt");
    }

    @Test void ofTwoTheOneWithTheNameOfAndroid() {
        assertThat(found(Set.of("vendor.bluetooth-default", "mtkbt"), MEDIATEK, STOCK)).isEqualTo("vendor.bluetooth-default");
        // the same one in two files is one
        assertThat(found(Set.of("vendor.bluetooth-default"), STOCK, STOCK)).isEqualTo("vendor.bluetooth-default");
    }

    @Test void nobodyOrTwoIsNoAnswer() {
        assertThat(found(Set.of(), STOCK, MEDIATEK)).isNull();
        assertThat(found(Set.of("vendor.bt-audio", "lights"), AUDIO, OTHER)).isNull();
        assertThat(found(Set.of("vendor.bluetooth-default", "second"), STOCK, STOCK.replace("vendor.bluetooth-default", "second"))).isNull();
    }
}
