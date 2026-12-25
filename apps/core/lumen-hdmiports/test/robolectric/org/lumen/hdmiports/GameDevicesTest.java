// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmiports;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.hardware.hdmi.HdmiDeviceInfo;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.lumen.hdmiports.GameDevice.Brand;
import org.robolectric.RobolectricTestRunner;

import java.util.Arrays;
import java.util.List;

/** The consoles in the device list of the framework, as the projectors' logs show such lists. */
@RunWith(RobolectricTestRunner.class)
public final class GameDevicesTest {
    private static final int UNKNOWN = HdmiDeviceInfo.VENDOR_ID_UNKNOWN, SONY = GameDevice.VENDOR_SONY, SELF = 0x6D746B;

    private static HdmiDeviceInfo device(String name, int vendor, int type, int address, int port) {
        return HdmiDeviceInfo.cecDeviceBuilder().setDisplayName(name).setVendorId(vendor).setDeviceType(type)
                .setLogicalAddress(address).setPhysicalAddress(port << 12).setPortId(port).build();
    }

    private static HdmiDeviceInfo playback(String name, int vendor, int port) {
        return device(name, vendor, HdmiDeviceInfo.DEVICE_PLAYBACK, 4, port);
    }

    private static final HdmiDeviceInfo OWN = device("Projector", SELF, HdmiDeviceInfo.DEVICE_TV, 0, 0);

    @Test
    public void aConsoleCountsOnItsOwnPort() {
        List<HdmiDeviceInfo> l = Arrays.asList(OWN, playback("PlayStation 5", SONY, 2));
        assertThat(GameDevices.find(l, 1)).isNull();
        GameDevices.Console c = GameDevices.find(l, 2);
        assertThat(c.brand).isEqualTo(Brand.PLAYSTATION);
        assertThat(c.label()).isEqualTo("PlayStation 5");
        assertThat(GameDevices.find(l, GameDevices.ANY_PORT).key()).isEqualTo(c.key());
    }

    @Test
    public void aSonyBluRayPlayerIsNoConsole() {
        List<HdmiDeviceInfo> l = Arrays.asList(playback("BDP-S6700", SONY, 1));
        assertThat(GameDevices.find(l, 1)).isNull();
        assertThat(GameDevices.settled(l, 1)).isTrue();
    }

    @Test
    public void aConsoleWithoutANameHasItsBrand() {
        GameDevices.Console c = GameDevices.find(Arrays.asList(playback("Playback_1", SONY, 1)), 1);
        assertThat(c.name).isNull();
        assertThat(c.label()).isEqualTo("PlayStation");
        assertWithMessage("its name makes it another entry").that(c.key())
                .isNotEqualTo(GameDevices.find(Arrays.asList(playback("PlayStation 5", SONY, 1)), 1).key());
    }

    @Test
    public void theVendorIdIsSilentWhereAnotherEntryHasTheName() {
        List<HdmiDeviceInfo> l = Arrays.asList(playback("Playback_1", SONY, 1), playback("BDP-S6700", SONY, 1));
        assertThat(GameDevices.find(l, 1)).isNull();
    }

    @Test
    public void aDeviceThatWasOnlyJustFoundIsNotSettled() {
        HdmiDeviceInfo found = playback("Playback_1", UNKNOWN, 1);
        assertThat(GameDevices.settled(Arrays.asList(OWN, found), 1)).isFalse();
        assertWithMessage("on the other port").that(GameDevices.settled(Arrays.asList(found), 2)).isTrue();
        assertThat(GameDevices.settled(Arrays.asList(found, playback("PlayStation 5", SONY, 1)), 1)).isTrue();
        assertThat(GameDevices.settled(Arrays.asList(playback("Playback_1", SONY, 1)), 1)).isTrue();
        assertThat(GameDevices.settled(null, 1)).isTrue();
    }

    @Test
    public void soundbarsAndTheProjectorSendNoPicture() {
        HdmiDeviceInfo soundbar = device("Switch bar", UNKNOWN, HdmiDeviceInfo.DEVICE_AUDIO_SYSTEM, 5, 1);
        HdmiDeviceInfo own = device("Switch", SELF, HdmiDeviceInfo.DEVICE_PLAYBACK, 8, 1);
        assertThat(GameDevices.sources(Arrays.asList(null, OWN, soundbar, own), GameDevices.ANY_PORT)).isEmpty();
        assertThat(GameDevices.find(null, 1)).isNull();
    }
}
