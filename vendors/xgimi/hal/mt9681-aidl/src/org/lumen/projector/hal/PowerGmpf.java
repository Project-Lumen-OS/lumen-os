// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.Parcel;
import android.os.RemoteException;

import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.model.Unit;
import org.lumen.projector.power.StrPrepare;

/**
 * The vendor's half of a sleep, and the light that goes off and on. Stock services.jar PowerManagerService.goToSleep(100) -> xgimiPrepareSleep (G0111 1.3.38, also G0082
 * and G0148): XgimiSmsController.gotoSleep(0, 0), then setScreenOnOff(false) when getScreenOnOff reads true ({@link StrPrepare}, the one rule of every family). In the
 * vendor (xgimi.hardware.gmpf-service PowerManagerImpl.goToSleep, type 0): standby stage 1 (vendor.xgimi.standby.stage), the power control's shutdown step, music player,
 * TV, eye protection and audio, then gmpf_wake_lock is released (taken by every wakeUp, which the power HAL sends on each STR resume). Without it the vendor only sleeps
 * at the kernel's suspend entry (power HAL APM_USER_SUSPEND -> goToSleep(2, 1)) and its wake lock stays held after the first resume. When the vendor control must stay
 * awake (PJLink, the serial control), stock skips Android's sleep and sends the light standby instead ({@code SleepSequences.lightStandby}).
 */
public final class PowerGmpf extends Gmpf implements StrPrepare.Vendor {
    /** setScreenOnOffWithAction's action: stock GmDisplayManager.EN_SCREEN_ACTION_SCREEN_ON_OFF, what shutScreen sends. */
    public static final int SCREEN_ACTION_ON_OFF = 1;

    /** gotoSleep's mode and type in xgimiPrepareSleep (StrPrepare). */
    public static final int MODE_STR = StrPrepare.MODE_STR;
    public static final int TYPE_PREPARE = StrPrepare.TYPE_PREPARE;
    /** gotoSleep's mode before a restart (0 before a power off), and its second type there: the vendor stops its parts. */
    public static final int MODE_RESTART = 1;
    public static final int TYPE_STOP = 1;
    /** gotoSleep's mode and type of the stock light standby (XgimiWindowManagerDomestic SleepThread): laser off, no STR. */
    public static final int MODE_LIGHT = 4;
    public static final int TYPE_LIGHT = 2;
    /** wakeUp's type at the end of the light standby (SleepThread: XgimiSmsController.wakeUp(2)). */
    public static final int WAKE_LIGHT = 2;
    /** SystemManager 248 getConsoleType: the USB serial type, the only one that keeps the serial control awake. */
    public static final int CONSOLE_USB_SERIAL = 2;

    private void goToSleep(int mode, int type) throws RemoteException {
        call(GmpfCall.GO_TO_SLEEP, p -> { p.writeInt(mode); p.writeInt(type); }, p -> null);
    }

    @Override public void vendorSleep() throws RemoteException { goToSleep(MODE_STR, TYPE_PREPARE); }

    /** PowerManager 6 goToSleep(MODE_LIGHT, TYPE_LIGHT). */
    public void lightSleep() throws RemoteException { goToSleep(MODE_LIGHT, TYPE_LIGHT); }

    /** PowerManager 6 goToSleep(MODE_STR | MODE_RESTART, TYPE_PREPARE | TYPE_STOP), only from {@code SleepSequences.halt}. Refused on a model without the trait halt_stop. */
    public void haltStep(boolean restart, boolean stop) throws RemoteException {
        if (!ModelMenu.haltStop(Unit.model())) throw new IllegalStateException("haltStep refused on model " + Unit.model() + " (nobody has read the shutdown of its stock)");
        goToSleep(restart ? MODE_RESTART : MODE_STR, stop ? TYPE_STOP : TYPE_PREPARE);
    }

    /** PowerManager 12 wakeUp(WAKE_LIGHT). */
    public void lightWake() throws RemoteException {
        call(GmpfCall.WAKE_UP, p -> p.writeInt(WAKE_LIGHT), Parcel::readInt);
    }

    /** SystemManager 225 getPJlinkEnable (no menu row in Lumen: the vendor flag as it is). */
    public boolean pjlinkOn() throws RemoteException {
        return call(GmpfCall.GET_PJLINK_ENABLE, null, Parcel::readBoolean);
    }

    /** SystemManager 221 getConsoleEnable (the serial port control switch), read on every model as stock does. */
    public boolean consoleOn() throws RemoteException {
        return call(GmpfCall.GET_CONSOLE_ENABLE, null, Parcel::readBoolean);
    }

    /** SystemManager 48 getBootMode. */
    public int bootMode() throws RemoteException {
        return call(GmpfCall.GET_BOOT_MODE, null, Parcel::readInt);
    }

    /** SystemManager 248 getConsoleType. */
    public int consoleType() throws RemoteException {
        return call(GmpfCall.GET_CONSOLE_TYPE, null, Parcel::readInt);
    }

    /** DisplayManager 168 setScreenOnOffWithAction(false, SCREEN_ACTION_ON_OFF); false = the vendor said no. */
    public boolean shutScreen() throws RemoteException {
        return call(GmpfCall.SET_SCREEN_ON_OFF_WITH_ACTION,
                p -> { p.writeBoolean(false); p.writeInt(SCREEN_ACTION_ON_OFF); }, Parcel::readBoolean);
    }

    /**
     * DisplayManager 168 setScreenOnOffWithAction(on, 4): the stock HDMI player's screen blank around a source switch
     * (lumen-hdmi SwitchBlank, xhplayer checkInSignal / signalIn / signal out / exitSignal), action 4 only.
     */
    public boolean switchScreen(boolean on) throws RemoteException {
        return call(GmpfCall.SET_SCREEN_ON_OFF_WITH_ACTION,
                p -> { p.writeBoolean(on); p.writeInt(org.lumen.hdmi.SwitchBlank.ACTION_SWITCH_SOURCE); }, Parcel::readBoolean);
    }

    /** DisplayManager 27 setScreenOnOff(on). */
    public void setScreen(boolean on) throws RemoteException {
        call(GmpfCall.SET_SCREEN_ON_OFF, p -> p.writeBoolean(on), p -> null);
    }

    /** DisplayManager 67 getHumanDetectScreenOnOff(): false = the eye-protection blank holds the light off. */
    public boolean eyeScreenOn() throws RemoteException {
        return call(GmpfCall.GET_HUMAN_DETECT_SCREEN_ON_OFF, null, Parcel::readBoolean);
    }

    /** DisplayManager 66 setHumanDetectScreenOnOff(true): only ever true, the light back from that blank. */
    public void eyeScreenBack() throws RemoteException {
        call(GmpfCall.SET_HUMAN_DETECT_SCREEN_ON_OFF, p -> p.writeBoolean(true), Parcel::readBoolean);
    }
}
