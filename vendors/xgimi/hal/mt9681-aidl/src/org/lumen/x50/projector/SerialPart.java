// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import android.content.Context;

/** The stock serial port control (USB to RS-232 adapter): its page and the commands that arrive at the port. */
final class SerialPart implements ModelPart {
    @Override public Mt9681Rows rows(RowsEnv env) { return new SerialRows(env, new SerialGmpf()); }

    @Override public void start(Context app) { SerialPort.install(app); }

    @Override public void screenOn() { SerialPort.onScreenOn(); }
}
