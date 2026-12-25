// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hdmiports;

import org.junit.jupiter.api.Test;

import static com.google.common.truth.Truth.assertThat;

/** HdmiPort: what every app takes from the one state of a port. */
public final class HdmiPortTest {
    private static HdmiPort port(String device, String inputId, String child, int inputState) {
        return new HdmiPort(1, inputId, child, "HDMI 1", null, "other", HdmiPort.state(device), inputState, 0);
    }

    @Test
    void connectedIsEverythingThatIsOnThePort() {
        assertThat(port("on", "HW1", null, 0).connected()).isTrue();
        assertThat(port("asleep", "HW1", null, 1).connected()).isTrue();
        assertThat(port("no_signal", "HW1", null, 0).connected()).isTrue();
        assertThat(port("disconnected", "HW1", null, 2).connected()).isFalse();
        assertThat(port("unknown", "HW1", null, 2).connected()).isFalse();
        assertThat(port("a state of a later HDMI app", "HW1", null, 2).connected()).isFalse();
    }

    /** A port with 5 V and no CEC name once said "not connected" in one app and "connected" in another. */
    @Test
    void oneWordForAState() {
        assertThat(HdmiPort.wordKey(HdmiPort.ON)).isEqualTo("lumen_connected");
        assertThat(HdmiPort.wordKey(HdmiPort.ASLEEP)).isEqualTo("lumen_asleep");
        assertThat(HdmiPort.wordKey(HdmiPort.NO_SIGNAL)).isEqualTo("lumen_no_signal");
        assertThat(HdmiPort.wordKey(HdmiPort.DISCONNECTED)).isEqualTo("lumen_not_connected");
        assertThat(HdmiPort.wordKey(HdmiPort.UNKNOWN)).isEqualTo("lumen_not_connected");
        assertThat(HdmiPort.wordKey(9)).isEqualTo("lumen_not_connected");
    }

    @Test
    void namesOfTheProviderBothWays() {
        for (int s = HdmiPort.UNKNOWN; s <= HdmiPort.DISCONNECTED; s++) {
            assertThat(HdmiPort.state(HdmiPort.name(s))).isEqualTo(s);
        }
        assertThat(HdmiPort.name(-1)).isEqualTo("unknown");
    }

    @Test
    void theDeviceInputRoutesToTheDevice() {
        assertThat(port("on", "HW1", "HW1/cec4", 0).target()).isEqualTo("HW1/cec4");
        assertThat(port("on", "HW1", "", 0).target()).isEqualTo("HW1");
        assertThat(port("on", "HW1", null, 0).target()).isEqualTo("HW1");
    }

    @Test
    void pluggedIsTheFiveVolts() {
        assertThat(port("asleep", "HW1", null, 1).plugged()).isFalse();
        assertThat(port("no_signal", "HW1", null, 0).plugged()).isTrue();
    }
}
