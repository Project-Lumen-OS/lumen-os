// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.audio.SoundOutput;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.sound.OutputRows;
import org.lumen.projector.Ui;
import org.lumen.projector.audio.AiSoundEngine;
import org.lumen.projector.audio.SoundEq;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.hal.SoundEffect;

import java.util.function.Consumer;

/** Sound mode, eARC, sound output and format. */
final class HbSoundRows extends HbRows {
    HbSoundRows(AidlMenuFeatures menu) { super(menu); }

    @Override
    String writeHal(FeatureId feature, String value, boolean on, GmpfClient g, Gmpf2Client g2) throws Exception {
        switch (feature) {
            case SOUND_MODE:
                return setSoundMode(value, g);
            case SOUND_EARC:
                if (!org.lumen.projector.cec.EarcLink.setUser(() -> g.setEarc(on), on)) throw new IllegalStateException("TV 65 false");
                return null;
            default:
                return OTHER;
        }
    }

    /** HAL thread: sound mode, AI through the engine, the equalizer curve rewritten after a user change. */
    private String setSoundMode(String value, GmpfClient g) throws Exception {
        Integer w = HbMenuGates.SOUND_MODE.wire(value);
        if (w == null) throw new IllegalArgumentException("sound mode " + value);
        SoundEffect e = SoundEffect.fromWire(w);
        if (e == SoundEffect.AI) {
            AiSoundEngine.userChoseAi(g);
        } else {
            g.setSoundEffect(e);                                                // AUDIO 6
            AiSoundEngine.noteMode(e.wire, "user");
        }
        SoundProfiles.rememberMode(app, e);
        SoundEq.afterUserModeChange(g, "6(" + e.wire + ")");
        return null;
    }

    /** Sound output and audio format: lumen-audio SoundOutput, no HAL. */
    void setOutput(FeatureId feature, String value, Consumer<Result> cb) {
        boolean ok = feature == FeatureId.SOUND_OUTPUT ? SoundOutput.choose(OutputRows.kind(value)) : SoundOutput.chooseFormat(OutputRows.format(value));
        MenuState now = menu.state(last());
        Ui.main().post(() -> cb.accept(ok ? Result.done(now) : Result.refused(null, now)));
    }
}
