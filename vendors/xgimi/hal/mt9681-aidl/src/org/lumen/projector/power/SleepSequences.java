// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

import org.lumen.projector.hal.PowerGmpf;

import java.util.function.BooleanSupplier;

/**
 * The stock sleep's vendor sequence on the MT9681 family ({@link PowerGmpf}). Plain Java, HAL thread, host-tested
 * (VendorSleepTest).
 */
public final class SleepSequences {
    private SleepSequences() {}

    /**
     * Stock XgimiWindowManagerDomestic.needGotoSleep (G0111 1.3.38), why as text, or null: the light standby (laser
     * off, fan at its minimum, no STR, so PJLink and the serial control still answer) when PJLink is on, the serial control is on with console
     * type 2, or the boot mode is above 0; never with a temperature error (sys.xgimi.xrm.temperature_err) or an update
     * at boot (xgimi.ota.update.onboot 2). Stock reads every flag first, in this order. Its fourth case, the power key
     * defined as fake suspend (power_key_definition 4), has no Lumen setting, so it never holds here.
     */
    public static String lightStandby(PowerGmpf h, boolean temperatureErr, boolean otaOnBoot) throws Exception {
        boolean pjlink = h.pjlinkOn();
        boolean console = h.consoleOn();
        int boot = h.bootMode();
        int type = h.consoleType();
        if (temperatureErr || otaOnBoot) return null;
        boolean light = pjlink || (console && type == PowerGmpf.CONSOLE_USB_SERIAL) || boot > 0;
        return light ? "pjlink=" + pjlink + " console=" + console + " type=" + type + " boot=" + boot : null;
    }

    /**
     * One Android sleep in the stock order (XgimiWindowManagerDomestic.xgimiGotoSleep, then PowerManagerService
     * goToSleep(100)): the light standby (gotoSleep(4, 2)) when {@link #lightStandby} holds, which never asks
     * getShutdownMode; else the stock choice {@code powerOff} (getShutdownMode, the core's power.SleepRule: true = this
     * sleep is a power off, then nothing is sent) and the STR prepare. {@code before} runs right before the light standby.
     * Returns the light standby's why, or null.
     */
    static String sleep(PowerGmpf h, boolean temperatureErr, boolean otaOnBoot, BooleanSupplier powerOff, Runnable before) throws Exception {
        String light = lightStandby(h, temperatureErr, otaOnBoot);
        if (light != null) {
            before.run();
            h.lightSleep();
        } else if (!powerOff.getAsBoolean()) {
            prepare(h);
        }
        return light;
    }

    /**
     * What the stock sends before Android goes down, for a power off or a restart: gotoSleep(mode, 0), then gotoSleep(mode, 1), mode 1 before a
     * restart (services.jar PowerManagerService.shutdownOrRebootInternal, read in G0111 1.2.54, one package with the G0100).
     */
    static void halt(PowerGmpf h, boolean restart) throws Exception {
        h.haltStep(restart, false);
        h.haltStep(restart, true);
    }

    /** As stock xgimiPrepareSleep: gotoSleep(0, 0), then the light off when it still reads on (one rule, StrPrepare). */
    static void prepare(PowerGmpf h) throws Exception {
        StrPrepare.prepare(h);
    }
}
