// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertWithMessage;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

/** The strip of frames on the card (assets/gamemenu): every console has its 30 of the turn and its 24 at rest, each a WebP of 600 x 360 that can be seen through and does not move by itself. */
final class FramesTest {
    private static final Path DIR = Path.of(System.getProperty("frames"));

    @Test void everyConsoleHasItsFrames() throws Exception {
        Set<String> names = new TreeSet<>();
        for (int i = 0; i < 30; i++) names.add(String.format("turn_%02d.webp", i));
        for (int i = 0; i < 24; i++) names.add(String.format("idle_%02d.webp", i));
        for (String theme : GmModel.FRAME_THEMES) {
            Set<String> have = new TreeSet<>();
            try (var all = Files.list(DIR.resolve(theme))) { all.forEach(p -> have.add(p.getFileName().toString())); }
            assertWithMessage(theme).that(have).isEqualTo(names);
            for (String name : names) assertWithMessage(theme + "/" + name).that(problem(Files.readAllBytes(DIR.resolve(theme).resolve(name)))).isEmpty();
        }
    }

    /** What is wrong with a frame, else "". */
    private static String problem(byte[] file) {
        ByteBuffer b = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN);
        if (file.length < 30 || !word(file, 0).equals("RIFF") || !word(file, 8).equals("WEBP")) return "no WebP";
        if (b.getInt(4) + 8 != file.length) return "its size is not the one that it says";
        List<String> parts = new ArrayList<>();
        for (int at = 12; at + 8 <= file.length; at += 8 + b.getInt(at + 4) + (b.getInt(at + 4) & 1)) parts.add(word(file, at));
        if (!parts.get(0).equals("VP8X") || (file[20] & 0x10) == 0) return "it cannot be seen through";
        if ((file[20] & 0x02) != 0 || parts.contains("ANIM") || parts.contains("ANMF")) return "it moves by itself, and Android shows its first picture only";
        int w = 1 + (b.getInt(24) & 0xFFFFFF), h = 1 + (b.getInt(26) >>> 8);
        if (w != 600 || h != 360) return w + " x " + h;
        return parts.contains("VP8 ") || parts.contains("VP8L") ? "" : "no picture in it";
    }

    private static String word(byte[] file, int at) { return new String(file, at, 4, StandardCharsets.ISO_8859_1); }
}
