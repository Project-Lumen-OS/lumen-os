// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.projector.audio.SoundSequences;
import org.lumen.projector.hal.SoundGmpf;

import static org.lumen.projector.panel.MenuTokens.*;

/**
 * Sound mode, strong effect, volume balance and what the equalizer has now (the key sound switch is the Android side's,
 * Mt9681Features.Host). A row that makes the vendor change its sound tells the equalizer, whose filters it turns off then.
 */
final class Mt9681SoundRows extends Mt9681Rows {
    Mt9681SoundRows(RowsEnv env) {
        super(env);
        SoundGmpf sound = env.sound;
        choice(FeatureId.SOUND_MODE, SoundSequences.MODES)
                .reads(() -> word(SoundSequences.MODES.word(sound.soundEffect())))
                .sets(mode -> {
                    sound.soundEffectSet(mode);
                    host.soundChanged("sound mode " + mode);
                    return sound.soundEffect();
                });
        reads(b -> {
            int process = SoundSequences.process(sound);
            b.put(FeatureId.SOUND_ENHANCEMENT, enhancementToken(process));
            b.put(FeatureId.SOUND_EQ, host.equalizer(sound.soundEffect(), process));
        }, FeatureId.SOUND_ENHANCEMENT, FeatureId.SOUND_EQ);
        choice(FeatureId.SOUND_ENHANCEMENT, ENHANCEMENT).sends(type -> {
            boolean took = SoundSequences.processSet(sound, type, () -> host.pause(SoundGmpf.READ_BACK_MS));
            host.soundChanged("sound process " + type);
            return took;
        });
        toggle(FeatureId.SOUND_LEVELING).reads(sound::volumeBalance).sets(want -> {
            sound.volumeBalanceSet(want);
            host.soundChanged("volume balance " + want);
            return sound.volumeBalance();
        });
    }
}
