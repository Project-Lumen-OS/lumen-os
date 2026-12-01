// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.home.data;

import org.lumen.hdmiports.HdmiPort;

import java.util.function.IntFunction;

/**
 * An Inputs chip from the one port state (lumen-hdmiports HdmiPort, made by org.lumen.tvinput PortRule): when it is
 * greyed (nothing connected, HdmiPort.connected) and its two lines, the port's name over the device's name while
 * something is connected, else the state's word. Home decides no state and words none on its own. Plain Java,
 * host-tested (PortChipTest).
 */
public final class PortChip {
    /** TvInputManager.INPUT_STATE_CONNECTED / CONNECTED_STANDBY. */
    private static final int TIF_CONNECTED = 0, TIF_STANDBY = 1;

    private PortChip() {}

    /** Another TV input's input (not an HDMI port of ours): its framework state as a port state. */
    public static int ofTif(int tif) {
        return tif == TIF_CONNECTED ? HdmiPort.ON : tif == TIF_STANDBY ? HdmiPort.ASLEEP : HdmiPort.DISCONNECTED;
    }

    /** The chip is greyed: nothing on the port. */
    public static boolean off(int state) {
        return !HdmiPort.connected(state);
    }

    /**
     * The chip's lines of an INPUT card from InputSource ({@code desc}: the port's name, {@code title}: the name of
     * what is on it, empty without one): the port's name on top, below it that name while something is connected, else
     * the state's word ({@code words}: HdmiPorts.words, the one wording).
     */
    public static void lines(Card k, IntFunction<String> words) {
        String name = k.title == null ? "" : k.title.trim();
        k.title = k.desc == null || k.desc.isEmpty() ? name : k.desc;
        k.meta = off(k.state) || name.isEmpty() ? words.apply(k.state) : name;
    }
}
