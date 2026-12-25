// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.projector.power.StrPrepare;

import java.util.function.BooleanSupplier;

/**
 * The stock sleep's vendor sequence on the X50 family ({@link SleepHal}). Plain Java, HAL thread, host-tested
 * (VendorSleepTest).
 */
final class SleepSequences {
    private SleepSequences() {}

    /**
     * Stock XgimiWindowManagerDomestic.needGotoSleep (G0111 1.3.38), why as text, or null: the light standby (laser
     * off, fan at its minimum, no STR, so PJLink and the serial control still answer) when PJLink is on, the serial control is on with console
     * type 2, or the boot mode is above 0; never with a temperature error (sys.xgimi.xrm.temperature_err) or an update
     * at boot (xgimi.ota.update.onboot 2). Stock reads every flag first, in this order. Its fourth case, the power key
     * defined as fake suspend (power_key_definition 4), has no Lumen setting, so it never holds here.
     */
    static String lightStandby(SleepHal h, boolean temperatureErr, boolean otaOnBoot) throws Exception {
        boolean pjlink = h.pjlinkOn();
        boolean console = h.consoleOn();
        int boot = h.bootMode();
        int type = h.consoleType();
        if (temperatureErr || otaOnBoot) return null;
        boolean light = pjlink || (console && type == SleepHal.CONSOLE_USB_SERIAL) || boot > 0;
        return light ? "pjlink=" + pjlink + " console=" + console + " type=" + type + " boot=" + boot : null;
    }

    /**
     * One Android sleep in the stock order (XgimiWindowManagerDomestic.xgimiGotoSleep, then PowerManagerService
     * goToSleep(100)): the light standby (gotoSleep(4, 2)) when {@link #lightStandby} holds, which never asks
     * getShutdownMode; else the stock choice {@code powerOff} (getShutdownMode, the core's power.SleepRule: true = this
     * sleep is a power off, then nothing is sent) and the STR prepare. Returns the light standby's why, or null.
     */
    static String sleep(SleepHal h, boolean temperatureErr, boolean otaOnBoot, BooleanSupplier powerOff) throws Exception {
        String light = lightStandby(h, temperatureErr, otaOnBoot);
        if (light != null) h.lightSleep();
        else if (!powerOff.getAsBoolean()) prepare(h);
        return light;
    }

    /** As stock xgimiPrepareSleep: gotoSleep(0, 0), then the light off when it still reads on (one rule, StrPrepare). */
    static void prepare(SleepHal h) throws Exception {
        StrPrepare.prepare(h);
    }
}
