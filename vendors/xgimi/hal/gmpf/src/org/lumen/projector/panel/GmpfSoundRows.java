// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.audio.SoundOutput;
import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.sound.OutputRows;
import org.lumen.projector.audio.AiSoundEngine;
import org.lumen.projector.audio.GmpfPeq;
import org.lumen.projector.hal.Gmpf2Client;
import org.lumen.projector.hal.GmpfClient;
import org.lumen.projector.hal.SoundEffect;

import java.util.function.Consumer;

/** Sound mode, sound output and its format. */
final class GmpfSoundRows extends GmpfRows {
    GmpfSoundRows(GmpfFeatures menu) {
        super(menu);
        row(FeatureId.SOUND_MODE, word -> mode(GmpfTables.SOUND_MODE.wire(word))).writes(this::mode);
    }

    private static SoundEffect mode(Integer wire) { return wire == null ? null : SoundEffect.fromWire(wire); }

    @Override boolean set(FeatureId f, String v, boolean confirmed, Consumer<Result> cb) {
        if (f != FeatureId.SOUND_OUTPUT && f != FeatureId.SOUND_FORMAT) return super.set(f, v, confirmed, cb);
        output(f, v, cb);
        return true;
    }

    /** AI follows the app in front (AiSoundEngine), the others are the tables of the amplifier; the vendor drops the equalizer. */
    private Result mode(SoundEffect e, GmpfClient g, Gmpf2Client g2) throws Exception {
        if (e == SoundEffect.AI) {
            AiSoundEngine.userChoseAi(g);
        } else {
            g.setSoundEffect(e);
            AiSoundEngine.noteMode(e.wire, "user");
        }
        SoundProfiles.rememberMode(app, e);
        GmpfPeq.afterVendorCall(g, "sound mode " + e.wire);
        return stock.tellsSound() ? Result.done(null, Note.text(text("panel_sound_mode") + ": " + name(e), false)) : null;
    }

    private String name(SoundEffect e) {
        if (e != SoundEffect.AI) return text(GmpfRules.soundName(e.wire));
        SoundEffect now = AiSoundEngine.shownSubMode();
        return text("sound_ai_sub", text(GmpfRules.soundName(now == null ? SoundEffect.MOVIE.wire : now.wire)));
    }

    /** Android's side of the sound, no vendor call of its own (lumen-audio SoundOutput). */
    private void output(FeatureId f, String v, Consumer<Result> cb) {
        boolean ok = f == FeatureId.SOUND_OUTPUT ? SoundOutput.choose(OutputRows.kind(v)) : SoundOutput.chooseFormat(OutputRows.format(v));
        menu.read(now -> {
            if (!ok) { cb.accept(Result.refused(null, now)); return; }
            if (!stock.tellsSound()) { cb.accept(Result.done(now)); return; }
            String name = now.label(f, v);
            cb.accept(Result.done(now, Note.text(name != null ? name : app.getText(MenuLabels.option(f, v)), true)));
        });
    }
}
