// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.panel;

import static com.google.common.truth.Truth.assertThat;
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

/** The still pictures of the card (assets/gamemenu): every console has one, a WebP of 600 x 360 that can be seen through and does not move by itself, and there is no other file. */
final class PictureTest {
    private static final Path DIR = Path.of(System.getProperty("pictures"));

    @Test void everyConsoleHasItsPicture() throws Exception {
        Set<String> names = new TreeSet<>(), have = new TreeSet<>();
        for (String theme : GmModel.CONSOLE_THEMES) names.add(GmModel.picturePath(theme));
        try (var all = Files.list(DIR)) { all.forEach(p -> have.add("gamemenu/" + p.getFileName())); }
        assertThat(have).isEqualTo(names);
        for (String name : names) assertWithMessage(name).that(problem(Files.readAllBytes(DIR.resolveSibling(name)))).isEmpty();
    }

    /** What is wrong with a picture, else "". */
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
