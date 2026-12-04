// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

import org.lumen.projector.hal.GmpfBase;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.hal.OutputTimingInfo;
import org.lumen.projector.panel.PanelRules;
import org.lumen.projector.panel.RefusalReason;

/**
 * The Z9X and RS 20 rule of the option Same contrast and DBLE everywhere (ContrastFields.Modes): whether stock lets the
 * held setting's own row write in the picture mode (raw IGmpf 666). The dynamic black row is refused in Office (666 6
 * or 25: PanelRules.dynamicBlack, stock office_mode_not_support_black_enhancement); the AI, local and dynamic contrast
 * rows have no picture mode rule (the parity report rows 24 to 27). Plain Java (the wire trace runs it).
 * Also the stock refusal of the original frame rate for Turn off Original frame rate in 3D ({@link #frameRefused}).
 */
public final class ContrastModes {
    private ContrastModes() {}

    public static boolean writable(String field, int pictureMode) {
        return !ContrastFields.BLACK.equals(field)
                || PanelRules.dynamicBlack(new PanelRules.In().pic(pictureMode)) == RefusalReason.NONE;
    }

    /**
     * Stock image_original_needle_display (PanelRules.nativeFpsOn): switching the original frame rate on is refused while
     * Ultra 120 Hz is on (157 getOutputTimingInfo); 3D is the engine's own condition. An unread value does not refuse.
     */
    public static boolean frameRefused(GmpfBase<?> g) {
        PanelRules.In in = new PanelRules.In();
        if (g instanceof GmpfClient) {
            try {
                OutputTimingInfo t = ((GmpfClient) g).getOutputTimingInfo();
                in.ultra120 = t == null ? null : t.isUltra120();
            } catch (Exception e) {
                in.ultra120 = null;
            }
        }
        return PanelRules.nativeFpsOn(in) != RefusalReason.NONE;
    }
}
