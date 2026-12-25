// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

/** The high altitude mode. */
final class AltitudePart implements ModelPart {
    @Override public X50Rows rows(X50RowsEnv env) { return new X50AltitudeRows(env, new AltitudeGmpf()); }
}
