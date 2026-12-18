// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.module.soundinfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.lumen.audio.CodecNames;
import org.lumen.moduleapi.CoreProtocol;
import org.lumen.scopes.Card;
import org.lumen.scopes.Fmt;

/**
 * What SoundInfo says on the card it hands Lumen Core's overlay host (Core API level 9, a declarative card: Core draws
 * it, hides it under every menu and removes it with the module): the format as the title, up to six short lines that
 * say what is shown and where it comes from, the room image and one bar per channel. The card itself (the limits, the
 * cut of a long line, the arguments of overlay.show) is lumen-scopes' {@link Card}, the one builder of every module;
 * the names of the formats are lumen-audio's {@link CodecNames}. Every card stays inside Core's limits
 * (OverlayCap.check, SoundInfoTest).
 */
final class SoundCard {
    /** The module's texts by resource name (Android: its string resources; the host test: English). */
    interface Texts {
        String get(String name, Object... args);
    }

    private SoundCard() {}

    /** The track's name as the industry writes it (product names, the same in every language). */
    static String title(Window w) {
        switch (w.codec) {
            case TRUEHD: return w.objects ? CodecNames.DOLBY_TRUEHD + CodecNames.ATMOS : CodecNames.DOLBY_TRUEHD;
            case EAC3: return w.objects ? CodecNames.DOLBY_DIGITAL_PLUS + CodecNames.ATMOS : CodecNames.DOLBY_DIGITAL_PLUS;
            case AC3: return CodecNames.DOLBY_DIGITAL;
            case DTS:
                if (w.dts == null) return CodecNames.DTS;
                switch (w.dts) {
                    case MA: return CodecNames.DTS_HD + " MA";
                    case HRA: return CodecNames.DTS_HD + " HRA";
                    case HD: return CodecNames.DTS_HD;
                    case EXPRESS: return CodecNames.DTS + " Express";
                    default: return CodecNames.DTS;
                }
            case PCM: return CodecNames.PCM;
            default: return Fmt.cut(w.codecId.startsWith("A_") ? w.codecId.substring(2) : w.codecId, CoreProtocol.CARD_TITLE_CHARS);
        }
    }

    /** The card for moment {@code index} of the stretch, with the meters as they are shown now. */
    static Map<String, Object> of(Window w, int index, float[] shown, Texts t) {
        Window.Moment m = index >= 0 && index < w.moments.size() ? w.moments.get(index) : null;
        Room.Motion[] motion = Room.motionAt(w.moments, index);
        List<String> lines = new ArrayList<>();
        StringBuilder facts = new StringBuilder(w.layout);
        if (w.objects && w.maxObjects > 0) join(facts, t.get("si_objects", w.maxObjects));
        if (w.rate > 0) join(facts, t.get("si_khz", khz(w.rate)));
        if (w.bitrate > 0) join(facts, t.get(w.peakRate ? "si_peak" : "si_rate", mbps(w.bitrate)));
        if (facts.length() > 0) lines.add(facts.toString());
        if (w.objects && w.maxObjects > 0) {
            int moving = 0;
            for (Room.Motion mo : motion) if (mo.moving) moving++;
            lines.add(t.get("si_now", Window.sounding(m), moving));
        } else if (w.objects) {
            lines.add(t.get("si_no_objects"));
        }
        if (w.channels.length > 0) lines.add(t.get("si_bars", String.join(" ", w.channels)));
        if (w.measured) lines.add(t.get("si_measured"));
        else if (w.channels.length > 0) lines.add(t.get("si_meta"));
        else if (w.codec == Window.Codec.DTS) lines.add(t.get("si_dtsx"));
        else lines.add(t.get("si_no_levels"));
        lines.add(t.get("si_source"));
        Card c = new Card().title(title(w));
        for (String line : lines) c.line(line);
        if (w.channels.length > 0 || w.maxObjects > 0) c.plot(Room.draw(w, m, motion), CoreProtocol.INK_ACCENT);
        if (w.channels.length > 0) {
            int[] bars = new int[Math.min(w.channels.length, CoreProtocol.CARD_BARS)];
            for (int i = 0; i < bars.length; i++) bars[i] = Levels.bar(shown != null && i < shown.length ? shown[i] : Levels.SILENT);
            c.bars(bars, Levels.RANGE_DB);
        }
        return c.args();
    }

    /** A card of one line: why there is nothing to show (the module's name as its title). */
    static Map<String, Object> status(String line, Texts t) {
        return new Card().title(t.get("soundinfo_name")).line(line).args();
    }

    private static void join(StringBuilder b, String part) {
        if (b.length() > 0) b.append(", ");
        b.append(part);
    }

    static String khz(int rate) {
        return rate % 1000 == 0 ? String.valueOf(rate / 1000) : String.format(Locale.ROOT, "%.1f", rate / 1000.0);
    }

    static String mbps(long bps) {
        return bps >= 1_000_000 ? String.format(Locale.ROOT, "%.1f", bps / 1e6)
                : String.format(Locale.ROOT, "%.2f", bps / 1e6);
    }
}
