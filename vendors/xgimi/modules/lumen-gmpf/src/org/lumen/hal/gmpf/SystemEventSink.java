// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hal.gmpf;

/**
 * Receives the vendor's system events (ISystemCallback.systemEvent: type, value) on a binder thread; 29 is a command of the serial port.
 * Must only post: the vendor holds the list of its listeners until the callback has answered.
 */
public interface SystemEventSink {
    void onSystemEvent(int type, String msg);
}
