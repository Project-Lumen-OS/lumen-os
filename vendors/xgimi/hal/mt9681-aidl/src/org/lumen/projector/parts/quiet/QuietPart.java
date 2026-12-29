// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.parts.quiet;

import org.lumen.projector.Mt9681Part;
import org.lumen.projector.panel.Mt9681Rows;
import org.lumen.projector.panel.RowsEnv;

/** The quiet mode. */
public final class QuietPart implements Mt9681Part {
    @Override public Mt9681Rows rows(RowsEnv env) { return new QuietRows(env, new QuietGmpf()); }
}
