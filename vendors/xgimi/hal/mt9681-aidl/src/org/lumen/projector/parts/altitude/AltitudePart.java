// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.altitude;

import org.lumen.projector.Mt9681Part;
import org.lumen.projector.panel.Mt9681Rows;
import org.lumen.projector.panel.RowsEnv;

/** The high altitude mode. */
public final class AltitudePart implements Mt9681Part {
    @Override public Mt9681Rows rows(RowsEnv env) { return new AltitudeRows(env, new AltitudeGmpf()); }
}
