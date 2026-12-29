// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.Parcel;
import android.os.RemoteException;
import android.os.SystemProperties;

import org.lumen.hal.HashRule;
import org.lumen.projector.model.ModelMenu;
import org.lumen.projector.model.Unit;

/** The fans, as the stock settings app drives them, only on a model and a firmware whose files somebody has read (ModelMenu, fan_steps). */
public final class FanGmpf extends Gmpf {
    /** The mode in which the vendor turns the fans by its temperatures. Below it are the fixed steps, 0 the slowest. */
    public static final int AUTO = 10;

    private static void guard(String what) {
        String m = Unit.model(), firmware = SystemProperties.get(HashRule.FIRMWARE_PROP, "");
        if (!ModelMenu.fanSteps(m, firmware)) throw new IllegalStateException(what + " refused on model " + m + " with " + firmware + " (nobody has read its fans)");
    }

    /** TemperatureManager 3 getFanMode: 0..{@link #AUTO}, or a number above it while the vendor has the fans for itself. */
    public int mode() throws RemoteException {
        guard("fan mode");
        return call(GmpfCall.GET_FAN_MODE, null, Parcel::readByte);
    }

    /** TemperatureManager 2 setFanMode. The vendor takes any byte and stores it, so nothing else than 0..{@link #AUTO} goes out. */
    public void modeSet(int mode) throws RemoteException {
        guard("fan mode set");
        if (mode < 0 || mode > AUTO) throw new IllegalArgumentException("fan mode " + mode);
        call(GmpfCall.SET_FAN_MODE, p -> p.writeByte((byte) mode), r -> null);
    }

    /** TemperatureManager 11 getFanStandMode: while it is on the stock does not switch between a step and auto. */
    public boolean standMode() throws RemoteException {
        guard("fan stand mode");
        return call(GmpfCall.GET_FAN_STAND_MODE, null, Parcel::readBoolean);
    }
}
