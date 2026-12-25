// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.projector.audio.SoundHal;
import org.lumen.projector.audio.SoundSequences;
import org.lumen.projector.hal.Sequences;
import org.lumen.projector.source.HdmiSequences;

import static org.lumen.menu.utils.MenuValues.onOff;
import static org.lumen.menu.utils.MenuValues.read;
import static org.lumen.projector.panel.MenuTokens.*;

/** Sound mode, strong effect, volume balance and eARC (the key sound switch is the Android side's, Mt9681Features.Host). */
final class Mt9681SoundRows extends Mt9681Rows {
    /** The stock sound page calls (Gmpf); null where the app has none: those rows read nothing and refuse writes. */
    private final SoundHal sound;

    Mt9681SoundRows(RowsEnv env) {
        super(env);
        this.sound = env.sound;
    }

    void readMode(MenuState.Builder b) {
        read(b, x -> x.put(FeatureId.SOUND_MODE, soundToken(hal.soundEffect())));
    }

    /** Strong effect and volume balance, after the sound mode as the stock page lists them. */
    void readEffects(MenuState.Builder b) {
        if (sound == null) return;
        read(b, x -> x.put(FeatureId.SOUND_ENHANCEMENT, enhancementToken(SoundSequences.process(sound))));
        read(b, x -> x.on(FeatureId.SOUND_LEVELING, sound.volumeBalance()));
    }

    void readEarc(MenuState.Builder b) {
        read(b, x -> x.on(FeatureId.SOUND_EARC, hdmi.earc()));
    }

    @Override public Result set(FeatureId feature, String value) throws Exception {
        switch (feature) {
            case SOUND_MODE: {
                int m = soundValue(value);
                if (m < 0 || !Sequences.isStockSoundMode(m)) throw new IllegalArgumentException("sound mode " + value);
                hal.soundEffectSet(m);
                return check(hal.soundEffect() == m);
            }
            case SOUND_ENHANCEMENT: {
                int type = enhancementType(value);
                if (type < 0) throw new IllegalArgumentException("sound enhancement " + value);
                if (sound == null) return Result.refused(R_UNAVAILABLE, readNow());
                return check(SoundSequences.processSet(sound, type, () -> host.pause(SoundHal.READ_BACK_MS)));
            }
            case SOUND_LEVELING: {
                if (sound == null) return Result.refused(R_UNAVAILABLE, readNow());
                boolean on = onOff(value);
                sound.volumeBalanceSet(on);
                return check(sound.volumeBalance() == on);
            }
            case SOUND_EARC: {
                boolean on = HdmiSequences.earcSet(hdmi, onOff(value));
                env.main.execute(() -> host.earcChanged(on));
                return check(on == onOff(value));
            }
            default:
                return null;
        }
    }
}
