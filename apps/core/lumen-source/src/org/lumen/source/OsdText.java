// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.source;

import org.lumen.hdmiports.GameDevice;
import org.lumen.hdmiports.HdmiPort;

/** The card's one line: the input's name, then the device's own name when it sent one ("HDMI 1 · PlayStation 5"). Pure. */
public final class OsdText {
    private OsdText() {}

    /** {@code name} alone when {@code device} has no name of its own ({@link GameDevice#realName}) or the same one. */
    public static String line(String name, String device) {
        String own = GameDevice.realName(device);
        return own == null || own.equalsIgnoreCase(name.trim()) ? name : name + HdmiPort.SEP + own;
    }
}
