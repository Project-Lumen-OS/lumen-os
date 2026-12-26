// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.remote;

import static com.google.common.truth.Truth.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.lumen.projector.SafeHandler;

import lumen.fake.World;

/** What a remote says of itself: it is asked once, no question stays open, and one that is silent is left alone after a while. */
final class RemoteFirmwareTest {
    private static final String ADDR = "F4:22:7A:00:00:01";

    private RemoteFirmware firmware;
    private World.Remote remote;

    @BeforeEach void aRemoteThatIsAwake() {
        World.reset();
        firmware = new RemoteFirmware(World.context(), SafeHandler.newThread("test"));
        remote = World.bondedRemote(ADDR, "XGIMI RC", 0x000d, 0x3841, true);
        remote.mute = false;
    }

    private void used(String addr) {
        firmware.used(World.device(addr));
        World.run(20_000);
        assertThat(World.gattsOpen).isEqualTo(0);
    }

    private static String known() { return RemoteFirmware.inUse(World.context()); }

    @Test void itIsAskedOnceAndRemembered() {
        assertThat(known()).isNull();
        remote.firmware = "B990C_CY03_CY_V1.0.0\0";
        used(ADDR);
        used(ADDR);
        assertThat(known()).isEqualTo("B990C_CY03_CY_V1.0.0");
        assertThat(World.gatts).isEqualTo(1);
    }

    @Test void theSoftwareRevisionCountsWhereTheFirmwareNamesNoRemote() {
        remote.firmware = "1.0.3";
        remote.software = "B940D_CY06_CY_V1.0.3";
        used(ADDR);
        assertThat(known()).isEqualTo("B940D_CY06_CY_V1.0.3");
    }

    @Test void anUnknownRemoteKeepsItsFirmwareRevision() {
        remote.firmware = "1.0.3";
        remote.software = "7";
        used(ADDR);
        assertThat(known()).isEqualTo("1.0.3");
    }

    @Test void aSilentRemoteIsLeftAlone() {
        remote.mute = true;
        for (int i = 0; i < 6; i++) used(ADDR);
        assertThat(World.gatts).isEqualTo(RemoteFirmware.TRIES);
        assertThat(known()).isNull();
    }

    @Test void theRemoteInUseCounts() {
        remote.firmware = "B940D_CY06_CY_V1.0.3";
        used(ADDR);
        World.Remote other = World.bondedRemote("F4:22:7A:00:00:02", "XGIMI RC", 0x000d, 0x3841, true);
        other.mute = false;
        other.firmware = "B990C_CY03_CY_V1.0.0";
        used(other.addr);
        assertThat(known()).isEqualTo("B990C_CY03_CY_V1.0.0");
        used(ADDR);
        assertThat(known()).isEqualTo("B940D_CY06_CY_V1.0.3");
        assertThat(World.gatts).isEqualTo(2);
    }

    @Test void whatIsSaidGoesWithTheBond() {
        remote.firmware = "B940D_CY06_CY_V1.0.3";
        used(ADDR);
        firmware.forget(ADDR);
        assertThat(known()).isNull();
        used(ADDR);
        assertThat(known()).isEqualTo("B940D_CY06_CY_V1.0.3");
    }

    /** The bond goes while the question is open: a late answer is not written down. */
    @Test void aLateAnswerIsNotHeard() {
        remote.firmware = "B940D_CY06_CY_V1.0.3";
        firmware.used(World.device(ADDR));
        World.run(550);
        firmware.forget(ADDR);
        World.run(20_000);
        assertThat(known()).isNull();
        assertThat(World.gattsOpen).isEqualTo(0);
    }
}
