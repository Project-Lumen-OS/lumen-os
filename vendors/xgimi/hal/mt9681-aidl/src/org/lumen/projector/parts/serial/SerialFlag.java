// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.serial;

import org.lumen.menu.FeatureId;

/** The on / off rows of the stock serial port control page after its switch: group reply, all reply, master mode. */
public enum SerialFlag {
    ACK_GROUP(FeatureId.SERIAL_ACK_GROUP),
    ACK_ALL(FeatureId.SERIAL_ACK_ALL),
    MASTER(FeatureId.SERIAL_MASTER);

    /** The menu row of the flag (the tests walk the rows by it). */
    final FeatureId feature;

    SerialFlag(FeatureId feature) { this.feature = feature; }
}
