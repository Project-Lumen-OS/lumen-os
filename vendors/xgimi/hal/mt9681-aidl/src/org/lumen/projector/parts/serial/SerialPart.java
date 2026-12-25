// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.serial;

import android.content.Context;

import org.lumen.projector.Mt9681Part;
import org.lumen.projector.panel.Mt9681Rows;
import org.lumen.projector.panel.RowsEnv;

/** The stock serial port control (USB to RS-232 adapter): its page and the commands that arrive at the port. */
public final class SerialPart implements Mt9681Part {
    @Override public Mt9681Rows rows(RowsEnv env) { return new SerialRows(env, new SerialGmpf()); }

    @Override public void start(Context app) { SerialPort.install(app); }

    @Override public void screenOn() { SerialPort.onScreenOn(); }
}
