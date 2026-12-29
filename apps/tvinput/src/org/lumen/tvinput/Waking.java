// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.tvinput;

import java.util.HashMap;
import java.util.Map;

/**
 * The devices that Lumen has woken over HDMI-CEC, by OK in the viewer or because their input was opened ({@link CecHelper#route}). One that starts sends
 * nothing for a while, and the framework may still list it in standby: until {@value #MS} ms have gone by the viewer says that it is turning on. Each
 * port has its own time. It ends early when the framework has the device on and then in standby again: somebody has switched it off. A device that went
 * to sleep a moment ago may still be listed as on when it is woken, and its first standby is that sleep. Any thread.
 */
final class Waking {
    static final long MS = 15_000;

    private static final class Device {
        final long since;
        /** The framework has had it as not on, and after that as on. */
        boolean slept, on;

        Device(long since, boolean slept) {
            this.since = since;
            this.slept = slept;
        }
    }

    private static final Map<Integer, Device> DEVICES = new HashMap<>();

    private Waking() {}

    /** The device on {@code port}, listed with {@code power}, is woken at {@code now} (uptime). */
    static synchronized void begins(int port, int power, long now) { DEVICES.put(port, new Device(now, power != PortRule.POWER_ON)); }

    /** The power status of the source on {@code port}, as the framework has it now. */
    static synchronized void seen(int port, int power) {
        Device d = DEVICES.get(port);
        if (d == null) return;
        if (power == PortRule.POWER_ON) d.on = d.slept;
        else if (PortRule.standby(power) && d.on) DEVICES.remove(port);
        else if (PortRule.standby(power)) d.slept = true;
    }

    /** For so many ms more the device on {@code port} is turning on, 0 = it is not. */
    static synchronized long left(int port, long now) {
        Device d = DEVICES.get(port);
        return d == null ? 0 : Math.max(0, d.since + MS - now);
    }
}
