// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.menu.PowerItem;
import org.lumen.projector.R;
import org.lumen.projector.ui.RoundTile;

/** The round tile of each {@link PowerItem} of the {@link PowerMenu}: its icon and its label. Turn off screen and the
 *  sleep timer carry the labels of their menu rows. */
final class PowerTiles {
    private PowerTiles() { }

    static int label(PowerItem item) {
        switch (item) {
            case SCREEN_OFF: return MenuLabels.title(FeatureId.LAMP_OFF);
            case SLEEP: return R.string.lumen_m_power_sleep;
            case POWER_OFF: return R.string.lumen_m_power_off;
            case RESTART: return R.string.lumen_m_power_restart;
            default: return MenuLabels.title(FeatureId.SETTINGS_SLEEP_TIMER);
        }
    }

    static int icon(PowerItem item) {
        switch (item) {
            case SCREEN_OFF: return RoundTile.ICON_SCREEN_OFF;
            case SLEEP: return RoundTile.ICON_SLEEP;
            case POWER_OFF: return RoundTile.ICON_POWER;
            case RESTART: return RoundTile.ICON_RESTART;
            default: return RoundTile.ICON_TIMER;
        }
    }
}
