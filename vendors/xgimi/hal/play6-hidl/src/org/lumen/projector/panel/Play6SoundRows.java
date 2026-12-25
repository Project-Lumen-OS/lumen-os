// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.audio.SoundOutput;
import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.sound.OutputRows;
import org.lumen.projector.hal.Play6Gmpf2;
import org.lumen.projector.hal.Play6Gmpf;
import org.lumen.projector.hal.Play6Values;

import java.util.function.Consumer;

/** Sound mode, eARC and the sound output. */
final class Play6SoundRows extends Play6Rows {
    Play6SoundRows(Play6Features menu) { super(menu); }

    @Override
    String writeHal(FeatureId feature, String value, boolean on, Play6Gmpf g, Play6Gmpf2 g2) throws Exception {
        switch (feature) {
            case SOUND_MODE: {
                Integer w = Play6MenuGates.SOUND_MODE.wire(value);
                if (w == null) throw new IllegalArgumentException("sound mode " + value);
                g.setSoundEffect(Play6Values.soundEffect(w));                        // 61
                org.lumen.projector.audio.P6SoundEq.afterSoundModeChange(app);
                return null;
            }
            case SOUND_EARC:
                if (!g.setEarc(on)) throw new IllegalStateException("633 returned false");
                return null;
            default:
                return OTHER;
        }
    }

    /** Sound output: lumen-audio SoundOutput, no HAL. */
    void setOutput(String value, Consumer<Result> cb) {
        if (!SoundOutput.choose(OutputRows.kind(value))) { refuse(cb, null); return; }
        menu.read(st -> cb.accept(Result.done(st)));
    }
}
