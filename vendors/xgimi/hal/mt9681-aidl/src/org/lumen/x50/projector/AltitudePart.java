// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

/** The high altitude mode. */
final class AltitudePart implements ModelPart {
    @Override public Mt9681Rows rows(RowsEnv env) { return new AltitudeRows(env, new AltitudeGmpf()); }
}
