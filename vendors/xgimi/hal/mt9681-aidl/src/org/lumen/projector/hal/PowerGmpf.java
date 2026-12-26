// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.Parcel;
import android.os.RemoteException;

import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.model.Unit;
import org.lumen.projector.power.LightHal;
import org.lumen.projector.power.SleepHal;

/** The vendor's half of a sleep, and the light that goes off and on. */
public final class PowerGmpf extends Gmpf implements SleepHal, LightHal {
    private void goToSleep(int mode, int type) throws RemoteException {
        call(GmpfCall.GO_TO_SLEEP, p -> { p.writeInt(mode); p.writeInt(type); }, p -> null);
    }

    @Override public void vendorSleep() throws RemoteException { goToSleep(SleepHal.MODE_STR, SleepHal.TYPE_PREPARE); }

    @Override public void lightSleep() throws RemoteException { goToSleep(SleepHal.MODE_LIGHT, SleepHal.TYPE_LIGHT); }

    @Override public void haltStep(boolean restart, boolean stop) throws RemoteException {
        if (!ModelMenu.haltStop(Unit.model())) throw new IllegalStateException("haltStep refused on model " + Unit.model() + " (nobody has read the shutdown of its stock)");
        goToSleep(restart ? SleepHal.MODE_RESTART : SleepHal.MODE_STR, stop ? SleepHal.TYPE_STOP : SleepHal.TYPE_PREPARE);
    }

    @Override public void lightWake() throws RemoteException {
        call(GmpfCall.WAKE_UP, p -> p.writeInt(SleepHal.WAKE_LIGHT), Parcel::readInt);
    }

    @Override public boolean pjlinkOn() throws RemoteException {
        return call(GmpfCall.GET_PJLINK_ENABLE, null, Parcel::readBoolean);
    }

    @Override public boolean consoleOn() throws RemoteException {
        return call(GmpfCall.GET_CONSOLE_ENABLE, null, Parcel::readBoolean);
    }

    @Override public int bootMode() throws RemoteException {
        return call(GmpfCall.GET_BOOT_MODE, null, Parcel::readInt);
    }

    @Override public int consoleType() throws RemoteException {
        return call(GmpfCall.GET_CONSOLE_TYPE, null, Parcel::readInt);
    }

    @Override public boolean shutScreen() throws RemoteException {
        return call(GmpfCall.SET_SCREEN_ON_OFF_WITH_ACTION,
                p -> { p.writeBoolean(false); p.writeInt(LightHal.SCREEN_ACTION_ON_OFF); }, Parcel::readBoolean);
    }

    /**
     * DisplayManager 168 setScreenOnOffWithAction(on, 4): the stock HDMI player's screen blank around a source switch
     * (lumen-hdmi SwitchBlank, xhplayer checkInSignal / signalIn / signal out / exitSignal), action 4 only.
     */
    public boolean switchScreen(boolean on) throws RemoteException {
        return call(GmpfCall.SET_SCREEN_ON_OFF_WITH_ACTION,
                p -> { p.writeBoolean(on); p.writeInt(org.lumen.hdmi.SwitchBlank.ACTION_SWITCH_SOURCE); }, Parcel::readBoolean);
    }

    @Override public void setScreen(boolean on) throws RemoteException {
        call(GmpfCall.SET_SCREEN_ON_OFF, p -> p.writeBoolean(on), p -> null);
    }

    @Override public boolean eyeScreenOn() throws RemoteException {
        return call(GmpfCall.GET_HUMAN_DETECT_SCREEN_ON_OFF, null, Parcel::readBoolean);
    }

    @Override public void eyeScreenBack() throws RemoteException {
        call(GmpfCall.SET_HUMAN_DETECT_SCREEN_ON_OFF, p -> p.writeBoolean(true), Parcel::readBoolean);
    }
}
