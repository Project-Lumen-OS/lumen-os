// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.control.Words;
import org.lumen.menu.FeatureId;
import org.lumen.projector.eye.EyeHal;
import org.lumen.projector.eye.EyeSequences;

import java.util.List;

import static org.lumen.projector.panel.MenuTokens.*;

/**
 * Eye protection: only the stock user-row calls (a switch, or a switch and modes, as the model's menu profile offers
 * them: RowsEnv.eyeModes); the cover belongs to LumenEyeGuard.
 */
public final class Mt9681EyeRows extends Mt9681Rows {
    private static final Words MODES = Words.of(EYE_FOLLOW, EyeHal.EYE_MODE_FOLLOW, EYE_REST, EyeHal.EYE_MODE_FULL);

    Mt9681EyeRows(RowsEnv env) {
        super(env);
        readsAlways(b -> b.put(FeatureId.EYE, word(value(EyeSequences.eyeSwitch(env.eye, env.props)))));
        row(FeatureId.EYE, word -> word).asks(word -> Mt9681Rules.eyeQuestion(word, switchNow())).sends(this::write);
    }

    /** The row's value for the switch as read: with modes the mode too, null for one that nobody knows. */
    private String value(boolean on) throws Exception { return !on ? EYE_OFF : env.eyeModes ? MODES.word(env.eye.eyeMode()) : EYE_ON; }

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

    /** The stock calls of {@code value}; true when the vendor reads it back. */
    public boolean write(String value) throws Exception {
        if (!values().contains(value)) throw new IllegalArgumentException("eye " + value);
        if (EYE_OFF.equals(value)) return !EyeSequences.eyeSet(env.eye, env.props, false);
        if (!env.eyeModes) return EyeSequences.eyeSet(env.eye, env.props, true);
        int mode = MODES.number(value);
        if (!EyeSequences.eyeSwitch(env.eye, env.props) && !EyeSequences.eyeSet(env.eye, env.props, true)) return false;
        return EyeSequences.eyeMode(env.eye, mode) == mode;
    }
}
