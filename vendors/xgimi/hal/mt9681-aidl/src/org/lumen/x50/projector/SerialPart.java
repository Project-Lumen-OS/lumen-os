// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.Context;

/** The stock serial port control (USB to RS-232 adapter): its page and the commands that arrive at the port. */
final class SerialPart implements ModelPart {
    @Override public X50Rows rows(X50RowsEnv env) { return new X50SerialRows(env, new SerialGmpf()); }

    @Override public void start(Context app) { X50Serial.install(app); }

    @Override public void screenOn() { X50Serial.onScreenOn(); }
}
