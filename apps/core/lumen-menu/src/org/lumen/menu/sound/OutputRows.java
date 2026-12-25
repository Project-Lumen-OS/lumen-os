// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.menu.sound;

import org.lumen.audio.OutputDevice;
import org.lumen.audio.OutputRules;
import org.lumen.audio.OutputState;
import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuState;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The rows Sound output and Audio format of every projector: lumen-audio's state in the words of the menu. The adapters put it
 * into what they read and send a choice to SoundOutput. Plain Java.
 */
public final class OutputRows {
    /** The soundbar's row while the eARC link is up: a name, the same in every language. */
    private static final String EARC = "HDMI eARC";
    private static final String PASSTHROUGH = "passthrough";

    private OutputRows() {}

    /** {@code s} null (the owner has not started): nothing. */
    public static void put(MenuState.Builder b, OutputState s) {
        if (s == null) return;
        List<String> tokens = new ArrayList<>();
        for (OutputDevice d : s.rows) {
            String t = token(d.kind);
            tokens.add(t);
            if (d.kind.equals(OutputDevice.BT) || d.kind.equals(OutputDevice.USB)) b.label(FeatureId.SOUND_OUTPUT, t, d.name);
            if (d.earc) b.label(FeatureId.SOUND_OUTPUT, t, EARC);
        }
        b.options(FeatureId.SOUND_OUTPUT, tokens).put(FeatureId.SOUND_OUTPUT, token(s.shown));
        if (s.format == null) return;
        b.put(FeatureId.SOUND_FORMAT, s.format.equals(OutputRules.BYPASS) ? PASSTHROUGH : s.format);
        b.hideIf(FeatureId.SOUND_FORMAT, !s.formatShown);
    }

    /** The output kind of a sound.output token. */
    public static String kind(String token) { return token == null ? null : token.toUpperCase(Locale.ROOT); }

    /** The digital_output_format value of a sound.format token. */
    public static String format(String token) { return PASSTHROUGH.equals(token) ? OutputRules.BYPASS : token; }

    private static String token(String kind) { return kind.toLowerCase(Locale.ROOT); }
}
