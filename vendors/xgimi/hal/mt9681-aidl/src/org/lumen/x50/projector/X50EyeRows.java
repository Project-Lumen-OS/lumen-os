// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.x50.projector;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;

import static org.lumen.menu.utils.MenuValues.read;
import static org.lumen.x50.projector.X50MenuTokens.*;

/**
 * Eye protection: only the stock user-row calls (a switch, or a switch and modes, as the model's menu profile offers
 * them: X50RowsEnv.eyeModes); the cover belongs to LumenEyeGuard.
 */
final class X50EyeRows extends X50Rows {
    X50EyeRows(X50RowsEnv env) { super(env); }

    void readRows(MenuState.Builder b) {
        read(b, x -> {
            Boolean on = Sequences.eyeSwitch(hal, env.props);
            if (!env.eyeModes) {
                x.put(FeatureId.EYE, eyeSwitchToken(on));
                return;
            }
            Integer mode = null;
            if (on) mode = hal.eyeMode();
            x.put(FeatureId.EYE, eyeToken(on, mode));
        });
    }

    /** The switch now (62, published for the installer), null when the vendor does not answer. */
    Boolean switchNow() {
        try {
            return Sequences.eyeSwitch(hal, env.props);
        } catch (Exception e) {
            return null;
        }
    }

    @Override Result set(FeatureId feature, String value) throws Exception {
        if (FeatureId.EYE != feature) return null;
        if (EYE_OFF.equals(value)) return check(!Sequences.eyeSet(hal, env.props, false));
        if (!env.eyeModes) {
            if (!EYE_ON.equals(value)) throw new IllegalArgumentException("eye " + value);
            return check(Sequences.eyeSet(hal, env.props, true));
        }
        int mode = EYE_FOLLOW.equals(value) ? Hal.EYE_MODE_FOLLOW : EYE_REST.equals(value) ? Hal.EYE_MODE_FULL : -1;
        if (mode < 0) throw new IllegalArgumentException("eye " + value);
        if (!Sequences.eyeSwitch(hal, env.props) && !Sequences.eyeSet(hal, env.props, true)) return check(false);
        return check(Sequences.eyeMode(hal, mode) == mode);
    }
}
