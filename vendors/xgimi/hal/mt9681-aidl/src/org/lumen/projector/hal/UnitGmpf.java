// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import android.os.Parcel;
import android.os.RemoteException;

/** What the projector says of itself, only reads: temperatures, hours of use, the version of the light engine. */
public final class UnitGmpf extends Gmpf {
    public int systemTemperature() throws RemoteException {
        return call(GmpfCall.GET_SYSTEM_TEMPERATURE, null, Parcel::readByte);
    }

    /**
     * SystemManager 206 getMachineUsageTime(1): the projector's minutes of use, read only (Settings > About, Mt9681Modules), as
     * stock newsettings SysInfoRepository.getDeviceUsedTime.
     */
    public int machineMinutes() throws RemoteException {
        return call(GmpfCall.GET_MACHINE_USAGE_TIME, p -> p.writeInt(1), Parcel::readInt);
    }

    /**
     * DisplayManager 176 getLightUsageInfo: the light sources' use as the vendor's JSON (light_id 0 = the light source,
     * usage_time in seconds), read only (Settings > About, Mt9681Modules), as stock SysInfoRepository.getLightUsedTime.
     */
    public String lightUsageInfo() throws RemoteException {
        return call(GmpfCall.GET_LIGHT_USAGE_INFO, null, Parcel::readString);
    }

    /** DisplayManager 37 getDlpImageVersion: the light engine line with the FPGA firmware, read only (About, Mt9681Modules). */
    public String dlpImageVersion() throws RemoteException {
        return call(GmpfCall.GET_DLP_IMAGE_VERSION, null, Parcel::readString);
    }
    /** TemperatureManager sensor 5: the red laser (xgimiconfig tempctrl_pid.json, LumenSensors X50HalSource). */
    private static final byte RED_LASER_SENSOR = 5;
    /** TemperatureManager sensor 2: the DMD (entry 2 "DMD" of tempctrl_pid.json on every MT9681 model, 36 C on G0111). */
    private static final byte DMD_SENSOR = 2;

    /** TemperatureManager 7 getTemperatureFromSensor(5): the red laser in degrees C (LumenSensors X50HalSource). */
    public int laserTemperature() throws RemoteException {
        return call(GmpfCall.GET_TEMPERATURE_FROM_SENSOR, p -> p.writeByte(RED_LASER_SENSOR), Parcel::readByte);
    }

    /** TemperatureManager 7 getTemperatureFromSensor(2): the DMD in degrees C, the sensor the vendor's fan loop follows. */
    public int dmdTemperature() throws RemoteException {
        return call(GmpfCall.GET_TEMPERATURE_FROM_SENSOR, p -> p.writeByte(DMD_SENSOR), Parcel::readByte);
    }
}
