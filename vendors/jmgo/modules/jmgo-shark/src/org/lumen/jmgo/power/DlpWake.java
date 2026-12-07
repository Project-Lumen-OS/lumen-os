// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.jmgo.power;

/** What {@link DlpPower#wake} asks the host to do. */
public enum DlpWake {
    /** not asleep: nothing to do */
    NONE,
    /** run {@link DlpPower#lightOn} after {@link DlpPower#WAKE_DELAY_MS} */
    LIGHT,
    /** the kernel flag says this was no real wake: put Android back to sleep, the light stays off */
    SLEEP_AGAIN
}
