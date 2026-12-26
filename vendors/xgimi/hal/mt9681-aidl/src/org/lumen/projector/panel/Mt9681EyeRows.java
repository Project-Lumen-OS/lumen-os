// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.eye.EyeHal;
import org.lumen.projector.eye.EyeSequences;

import java.util.List;

import static org.lumen.menu.utils.MenuValues.read;
import static org.lumen.projector.panel.MenuTokens.*;

/**
 * Eye protection: only the stock user-row calls (a switch, or a switch and modes, as the model's menu profile offers
 * them: RowsEnv.eyeModes); the cover belongs to LumenEyeGuard.
 */
public final class Mt9681EyeRows extends Mt9681Rows {
    Mt9681EyeRows(RowsEnv env) { super(env); }

    public void readRows(MenuState.Builder b) {
        read(b, x -> x.put(FeatureId.EYE, word(value(EyeSequences.eyeSwitch(env.eye, env.props)))));
    }

    /** The row's value for the switch as read: with modes the mode too, null for one that nobody knows. */
    private String value(boolean on) throws Exception {
        return env.eyeModes ? eyeToken(on, on ? env.eye.eyeMode() : null) : eyeSwitchToken(on);
    }

    /** What the row can be set to: off first. A model whose menu has no such row (MIRA, AURA) has the switch. */
    public List<String> values() { return env.eyeModes ? List.of(EYE_OFF, EYE_FOLLOW, EYE_REST) : List.of(EYE_OFF, EYE_ON); }

    /** The switch now (62, published for the installer), null when the vendor does not answer. */
    public Boolean switchNow() {
        try {
            return EyeSequences.eyeSwitch(env.eye, env.props);
        } catch (Exception e) {
            return null;
        }
    }

    /** {@link #value} for {@code on}, null when the vendor does not answer. */
    public String valueNow(boolean on) {
        try {
            return value(on);
        } catch (Exception e) {
            return null;
        }
    }

    @Override public Result set(FeatureId feature, String value) throws Exception {
        return FeatureId.EYE == feature ? check(write(value)) : null;
    }

    /** The stock calls of {@code value}; true when the vendor reads it back. */
    public boolean write(String value) throws Exception {
        if (EYE_OFF.equals(value)) return !EyeSequences.eyeSet(env.eye, env.props, false);
        if (!env.eyeModes) {
            if (!EYE_ON.equals(value)) throw new IllegalArgumentException("eye " + value);
            return EyeSequences.eyeSet(env.eye, env.props, true);
        }
        int mode = EYE_FOLLOW.equals(value) ? EyeHal.EYE_MODE_FOLLOW : EYE_REST.equals(value) ? EyeHal.EYE_MODE_FULL : -1;
        if (mode < 0) throw new IllegalArgumentException("eye " + value);
        if (!EyeSequences.eyeSwitch(env.eye, env.props) && !EyeSequences.eyeSet(env.eye, env.props, true)) return false;
        return EyeSequences.eyeMode(env.eye, mode) == mode;
    }
}
