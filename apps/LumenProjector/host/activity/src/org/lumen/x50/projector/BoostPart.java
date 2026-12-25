// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

/** The Boost step of the light level. */
final class BoostPart implements ModelPart {
    @Override public X50Rows rows(X50RowsEnv env) { return new X50BoostRows(env, new BoostGmpf()); }
}
