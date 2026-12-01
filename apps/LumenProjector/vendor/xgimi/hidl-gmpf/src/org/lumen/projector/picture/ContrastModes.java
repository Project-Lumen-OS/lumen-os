// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

import org.lumen.projector.panel.PanelRules;
import org.lumen.projector.panel.RefusalReason;

/**
 * The Z9X and RS 20 rule of the option Same contrast and DBLE everywhere (ContrastFields.Modes): whether stock lets the
 * held setting's own row write in the picture mode (raw IGmpf 666). The dynamic black row is refused in Office (666 6
 * or 25: PanelRules.dynamicBlack, stock office_mode_not_support_black_enhancement); the AI, local and dynamic contrast
 * rows have no picture mode rule (the parity report rows 24 to 27). Plain Java (the wire trace runs it).
 */
public final class ContrastModes {
    private ContrastModes() {}

    public static boolean writable(String field, int pictureMode) {
        return !ContrastFields.BLACK.equals(field)
                || PanelRules.dynamicBlack(new PanelRules.In().pic(pictureMode)) == RefusalReason.NONE;
    }
}
