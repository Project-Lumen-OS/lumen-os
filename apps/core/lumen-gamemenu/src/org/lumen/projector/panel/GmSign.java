// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.projector.R;

/** The icons of the game menu beside those of its items and presets. */
enum GmSign implements GmSpot {
    INFO(R.drawable.lumen_qpd_ic_info), GEAR(R.drawable.lumen_gm_ic_gear), MOVE(R.drawable.lumen_gm_ic_move), SPEED(R.drawable.lumen_gm_ic_zap),
    /** a computer behind the port */
    APPLE(R.drawable.lumen_gm_ic_apple), WINDOWS(R.drawable.lumen_gm_ic_windows), COMPUTER(R.drawable.lumen_gm_ic_laptop);

    private final int icon;

    GmSign(int icon) { this.icon = icon; }

    @Override public int icon() { return icon; }

    /** The computer that {@code theme} is, null for a console. */
    static GmSign computer(String theme) {
        return switch (theme) {
            case GmTheme.APPLE -> APPLE;
            case GmTheme.WINDOWS -> WINDOWS;
            case GmTheme.COMPUTER -> COMPUTER;
            default -> null;
        };
    }
}
