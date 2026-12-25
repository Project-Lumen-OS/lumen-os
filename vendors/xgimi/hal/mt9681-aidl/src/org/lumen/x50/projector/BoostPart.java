// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

/** The Boost step of the light level. */
final class BoostPart implements ModelPart {
    @Override public Mt9681Rows rows(RowsEnv env) { return new BoostRows(env, new BoostGmpf()); }
}
