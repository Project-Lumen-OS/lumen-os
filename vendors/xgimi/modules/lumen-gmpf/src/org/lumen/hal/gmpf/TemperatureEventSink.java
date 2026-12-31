// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hal.gmpf;

/**
 * Receives the events of the vendor's guard over the heat (ITemperatureCallback.temperatureEvent: type, value) on a binder thread. Must only post: on HIDL the vendor
 * holds the list of its listeners until the callback has answered.
 */
public interface TemperatureEventSink {
    void onTemperatureEvent(int type, String msg);
}
