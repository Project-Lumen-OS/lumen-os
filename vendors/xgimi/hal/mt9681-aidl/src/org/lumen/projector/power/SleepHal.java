// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.power;

/**
 * The vendor half of the stock sleep on the MT9681 family (plain
 * Java). Stock services.jar PowerManagerService.goToSleep(100) -> xgimiPrepareSleep (G0111 1.3.38, also G0082 and
 * G0148): XgimiSmsController.gotoSleep(0, 0), then setScreenOnOff(false) when getScreenOnOff reads true. In the vendor
 * (xgimi.hardware.gmpf-service PowerManagerImpl.goToSleep, type 0): standby stage 1 (vendor.xgimi.standby.stage), the
 * power control's shutdown step, music player, TV, eye protection and audio, then gmpf_wake_lock is released (taken
 * by every wakeUp, which the power HAL sends on each STR resume). Without it the vendor only sleeps at the kernel's
 * suspend entry (power HAL APM_USER_SUSPEND -> goToSleep(2, 1)) and its wake lock stays held after the first resume.
 * When the vendor control must stay awake (PJLink, the serial control), stock skips Android's sleep and sends the
 * light standby instead ({@link SleepSequences#lightStandby}).
 * Every method is one call with stock values only (devices/g0111/research/allowed_lumenprojector.tsv). The STR prepare
 * is the one rule of every family ({@link StrPrepare}: vendorSleep, screenOn, setScreen).
 */
public interface SleepHal extends StrPrepare.Vendor {
    /** gotoSleep's mode and type in xgimiPrepareSleep (StrPrepare). */
    int MODE_STR = StrPrepare.MODE_STR;
    int TYPE_PREPARE = StrPrepare.TYPE_PREPARE;

    /** gotoSleep's mode before a restart (0 before a power off), and its second type there: the vendor stops its parts. */
    int MODE_RESTART = 1;
    int TYPE_STOP = 1;

    /** gotoSleep's mode and type of the stock light standby (XgimiWindowManagerDomestic SleepThread): laser off, no STR. */
    int MODE_LIGHT = 4;
    int TYPE_LIGHT = 2;
    /** wakeUp's type at the end of the light standby (SleepThread: XgimiSmsController.wakeUp(2)). */
    int WAKE_LIGHT = 2;
    /** SystemManager 248 getConsoleType: the USB serial type, the only one that keeps the serial control awake. */
    int CONSOLE_USB_SERIAL = 2;

    // StrPrepare.Vendor: PowerManager 6 goToSleep(MODE_STR, TYPE_PREPARE), DisplayManager 28 getScreenOnOff(),
    // DisplayManager 27 setScreenOnOff(on)

    /** PowerManager 6 goToSleep(MODE_STR | MODE_RESTART, TYPE_PREPARE | TYPE_STOP), only from {@link SleepSequences#halt}. Refused on a model without the trait halt_stop. */
    void haltStep(boolean restart, boolean stop) throws Exception;

    /** PowerManager 6 goToSleep(MODE_LIGHT, TYPE_LIGHT). */
    void lightSleep() throws Exception;

    /** PowerManager 12 wakeUp(WAKE_LIGHT). */
    void lightWake() throws Exception;

    /** SystemManager 225 getPJlinkEnable (no menu row in Lumen: the vendor flag as it is). */
    boolean pjlinkOn() throws Exception;

    /** SystemManager 221 getConsoleEnable (the serial port control switch), read on every model as stock does. */
    boolean consoleOn() throws Exception;

    /** SystemManager 48 getBootMode. */
    int bootMode() throws Exception;

    /** SystemManager 248 getConsoleType. */
    int consoleType() throws Exception;
}
