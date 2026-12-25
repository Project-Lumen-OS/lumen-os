// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import org.lumen.audio.SoundOutput;
import org.lumen.menu.FeatureId;
import org.lumen.menu.ProjectorFeatures.Note;
import org.lumen.menu.ProjectorFeatures.Result;
import org.lumen.menu.sound.OutputRows;
import org.lumen.projector.audio.AiSoundEngine;
import org.lumen.projector.audio.PeqEngine;
import org.lumen.projector.cec.EarcLink;
import org.lumen.projector.hal.SoundEffect;

import java.util.function.Consumer;

/** Sound mode, eARC, sound output and its format. */
final class GmpfSoundRows extends GmpfRows {
    GmpfSoundRows(GmpfFeatures menu) { super(menu); }

    @Override boolean set(FeatureId f, String v, boolean confirmed, Consumer<Result> cb) {
        switch (f) {
            case SOUND_MODE: return mode(f, v, cb);
            case SOUND_EARC: {
                final boolean on = "on".equals(v);
                if (!on && !"off".equals(v)) return false;
                menu.write(f, "eARC " + v, (g, g2) -> {
                    if (!EarcLink.setUser(() -> g.setEarc(on), on)) throw new IllegalStateException("the vendor said no");
                    return null;
                }, cb);
                return true;
            }
            case SOUND_OUTPUT:
            case SOUND_FORMAT:
                output(f, v, cb);
                return true;
            default:
                return false;
        }
    }

    /** AI follows the app in front (AiSoundEngine), the others are the tables of the amplifier; the vendor drops the equalizer. */
    private boolean mode(FeatureId f, String v, Consumer<Result> cb) {
        final Integer w = GmpfTables.SOUND_MODE.wire(v);
        final SoundEffect e = w == null ? null : SoundEffect.fromWire(w);
        if (e == null) return false;
        menu.write(f, "sound mode " + v, (g, g2) -> {
            if (e == SoundEffect.AI) {
                AiSoundEngine.userChoseAi(g);
            } else {
                g.setSoundEffect(e);
                AiSoundEngine.noteMode(e.wire, "user");
            }
            SoundProfiles.rememberMode(app, e);
            PeqEngine.afterVendorCall(g, "sound mode " + e.wire);
            return stock.tellsSound() ? Result.done(null, Note.text(text("panel_sound_mode") + ": " + name(e), false)) : null;
        }, cb);
        return true;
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
