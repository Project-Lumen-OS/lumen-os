// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.boost;

import org.lumen.projector.Mt9681Part;
import org.lumen.projector.panel.Mt9681Rows;
import org.lumen.projector.panel.RowsEnv;

/** The Boost step of the light level. */
public final class BoostPart implements Mt9681Part {
    @Override public Mt9681Rows rows(RowsEnv env) { return new BoostRows(env, new BoostGmpf()); }
}
