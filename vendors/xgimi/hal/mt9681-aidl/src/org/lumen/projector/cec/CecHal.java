// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.cec;

/**
 * The vendor HDMI-CEC wake calls of the MT9681 family (implemented by {@code Gmpf}, tested by Mt9681CecTest). Plain Java,
 * no Android type. Stock caller of the flag: newsettings signal/SignalRepository (setCEC, setDeviceAutoStart, isDeviceAutoStart)
 * through gmuiapi GmDeviceManager.setCecWakeUp / getCecWakeUpState = GmTvManager.
 */
public interface CecHal {
    /** GmTvManager 53 getCecWakeUpState: HDMI devices may turn the projector on (stock node signal_auto_startup). */
    boolean cecWakeUp() throws Exception;

    /** GmTvManager 52 setCecWakeUp(z). */
    boolean cecWakeUpSet(boolean on) throws Exception;

    /** GmTvManager 58 getWakeUpSource: the id of what ended the last STR sleep, HDMI-CEC = 4 (stock caller: XRMService). */
    int wakeUpSource() throws Exception;
}
