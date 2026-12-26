// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.serial;

import android.os.Parcel;
import android.os.RemoteException;

import org.lumen.menu.FeatureId;
import org.lumen.projector.hal.Gmpf;
import org.lumen.projector.hal.GmpfCall;
import org.lumen.xgimi.serial.SerialFlag;
import org.lumen.xgimi.serial.SerialHal;
import org.lumen.xgimi.serial.SerialId;

/**
 * The serial port control of the part rs232: its calls and the console events of the vendor.
 */
public final class SerialGmpf extends Gmpf implements SerialHal {
    static final String SYSTEM_CALLBACK = "xgimi.hardware.gmpf.ISystemCallback";

    @Override public boolean serialOn() throws RemoteException {
        extraGuard(FeatureId.SERIAL_SWITCH, "serialOn");
        return call(GmpfCall.GET_CONSOLE_ENABLE, null, Parcel::readBoolean);
    }

    @Override public boolean serialOnSet(boolean on) throws RemoteException {
        extraGuard(FeatureId.SERIAL_SWITCH, "serialOnSet");
        return call(GmpfCall.SET_CONSOLE_ENABLE, p -> p.writeBoolean(on), Parcel::readBoolean);
    }

    @Override public String serialId() throws RemoteException {
        extraGuard(FeatureId.SERIAL_SWITCH, "serialId");
        return call(GmpfCall.GET_CONSOLE_ID, null, Parcel::readString);
    }

    @Override public boolean serialIdSet(String group, int number) throws RemoteException {
        extraGuard(FeatureId.SERIAL_SWITCH, "serialIdSet");
        if (!SerialId.valid(group, number)) throw new IllegalArgumentException("console id " + group + "," + number);
        return call(GmpfCall.SET_CONSOLE_ID, p -> { p.writeString(group); p.writeInt(number); }, Parcel::readBoolean);
    }

    @Override public boolean serialFlag(SerialFlag flag) throws RemoteException {
        extraGuard(FeatureId.SERIAL_SWITCH, "serialFlag");
        switch (flag) {
            case ACK_GROUP: return call(GmpfCall.GET_CONSOLE_GROUP_ACK_ENABLE, null, Parcel::readBoolean);
            case ACK_ALL: return call(GmpfCall.GET_CONSOLE_ALL_ACK_ENABLE, null, Parcel::readBoolean);
            default: return call(GmpfCall.GET_CONSOLE_SERIES_HOST, null, Parcel::readBoolean);
        }
    }

    @Override public boolean serialFlagSet(SerialFlag flag, boolean on) throws RemoteException {
        extraGuard(FeatureId.SERIAL_SWITCH, "serialFlagSet");
        switch (flag) {
            case ACK_GROUP: return call(GmpfCall.SET_CONSOLE_GROUP_ACK_ENABLE, p -> p.writeBoolean(on), Parcel::readBoolean);
            case ACK_ALL: return call(GmpfCall.SET_CONSOLE_ALL_ACK_ENABLE, p -> p.writeBoolean(on), Parcel::readBoolean);
            default: return call(GmpfCall.SET_CONSOLE_SERIES_HOST, p -> p.writeBoolean(on), Parcel::readBoolean);
        }
    }

    @Override public boolean serialSync(int cmd, int value) throws RemoteException {
        extraGuard(FeatureId.SERIAL_SWITCH, "serialSync");
        return call(GmpfCall.SET_CONSOLE_CMD, p -> { p.writeInt(cmd); p.writeInt(value); }, Parcel::readBoolean);
    }

    /**
     * SystemManager 1 setSystemCallback(cb), the stock SystemManagerService registration of newsettings: event 29 is the
     * serial console's command (SerialPortControlRepository.observeRS232Listener). Once per vendor binder.
     */
    public boolean systemCallbackSet(EventSink sink) throws RemoteException {
        extraGuard(FeatureId.SERIAL_SWITCH, "systemCallbackSet");
        return registerCallback(GmpfCall.SET_SYSTEM_CALLBACK, SYSTEM_CALLBACK, sink);
    }
}
