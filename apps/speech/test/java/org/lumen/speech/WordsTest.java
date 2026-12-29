// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.speech;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

/** What the recogniser is given beside the sound: hints, parts of words, a language. */
final class WordsTest {
    private static final Path ROOT = Path.of(System.getProperty("lumen.root"));

    @Test
    void aHintIsInTheLettersOfTheLanguage() {
        List<String> said = Arrays.asList("Сделай погромче", "make it louder", "HDMI 1", "вк видео", "иви", "ТВ-каналы", "сделай  погромче ", null, "да", "don't stop");
        assertThat(Hints.of(said, Language.RU)).isEqualTo("сделай погромче/вк видео/иви/тв каналы");
        assertThat(Hints.of(said, Language.EN)).isEqualTo("MAKE IT LOUDER/DON'T STOP");
        assertThat(Hints.of(null, Language.RU)).isEmpty();
        List<String> many = new ArrayList<>();
        for (char a = 'а'; a <= 'я'; a++) for (char b = 'а'; b <= 'я'; b++) many.add("слово" + a + b);
        assertThat(Hints.of(many, Language.RU).split("/")).hasLength(Hints.MOST);
    }

    private static byte[] field(int number, int kind, byte[] value) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(number << 3 | kind);
        if (kind == 2) {
            if (value.length >= 128) o.write(value.length & 0x7f | 0x80);
            o.write(value.length >= 128 ? value.length >> 7 : value.length);
        }
        o.writeBytes(value);
        return o.toByteArray();
    }

    private static byte[] join(byte[]... all) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (byte[] a : all) o.writeBytes(a);
        return o.toByteArray();
    }

    private static byte[] score(float f) { return ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putFloat(f).array(); }

    @Test
    void thePartsOfWordsAreReadWithTheirScores() throws Exception {
        String part = "\u2581" + "а".repeat(80);                       // longer than one byte can count
        byte[] text = part.getBytes(StandardCharsets.UTF_8);
        byte[] piece = {10, 6, 24, 2, 24, 2, 24, 2}, name = {10, 6, 'w', 'r', 'o', 'n', 'g', '!'};   // whoever does not pass over a number takes it for one of these
        byte[] model = join(field(1, 2, join(field(1, 2, "<unk>".getBytes(StandardCharsets.UTF_8)), field(2, 5, score(0)), field(3, 0, new byte[] {2}), field(4, 1, name))),
                field(2, 2, new byte[] {1, 2, 3}), field(4, 1, piece), field(5, 5, new byte[4]), field(6, 0, new byte[] {(byte) 0x80, 1}),
                field(1, 2, join(field(1, 2, text), field(2, 5, score(-3.5f)))));
        assertThat(Vocabulary.lines(model)).isEqualTo("<unk>\t0.0\n" + part + "\t-3.5\n");
    }

    @Test
    void aNumberEndsWhereItEnds() {
        ByteBuffer b = ByteBuffer.wrap(new byte[] {0, 5, (byte) 0x81, 1});
        assertThat(Vocabulary.varint(b)).isEqualTo(0);
        assertThat(Vocabulary.varint(b)).isEqualTo(5);
        assertThat(Vocabulary.varint(b)).isEqualTo(129);
        byte[] endless = new byte[12];
        Arrays.fill(endless, 0, 10, (byte) 0x80);
        assertThrows(IllegalArgumentException.class, () -> Vocabulary.varint(ByteBuffer.wrap(endless)));
    }

    @Test
    void anotherFileIsNoModel() {
        for (byte[] b : new byte[][] {{}, {1 << 3 | 2, 100}, {1 << 3 | 3}, {(byte) 0x80}, {-1, -1, -1, -1, -1, -1, -1, -1, -1, -1, -1}, {4 << 3 | 1, 0}, {1 << 3 | 2, -1, -1, -1, -1, 127}}) {
            assertThrows(IOException.class, () -> Vocabulary.lines(b), Arrays.toString(b));
        }
    }

    @Test
    void aLanguageIsFoundByAnyOfItsNames() {
        for (String tag : new String[] {"ru", "ru-RU", "ru_KZ"}) assertThat(Language.of(tag)).isEqualTo(Language.RU);
        assertThat(Language.of("en-GB")).isEqualTo(Language.EN);
        assertThat(Language.of("de-DE")).isNull();
        java.util.Locale before = java.util.Locale.getDefault();
        try {
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag("ru-RU"));
            assertThat(Language.of(null)).isEqualTo(Language.RU);
            assertThat(Language.of("")).isEqualTo(Language.RU);
        } finally {
            java.util.Locale.setDefault(before);
        }
    }

    /** Every file comes over https from one commit, and has a SHA-256. */
    @Test
    void aPackCannotChangeAtItsPlace() {
        for (Language l : Language.values()) {
            assertThat(l.pack.id()).isEqualTo(l.code);
            assertThat(l.pack.parts().stream().map(Pack.Part::name)).containsExactly(Pack.ENCODER, Pack.DECODER, Pack.JOINER, Pack.TOKENS, Pack.PIECES);
            for (Pack.Part p : l.pack.parts()) {
                assertThat(l.pack.addresses(p)).hasSize(2);
                assertThat(l.pack.addresses(p).get(0)).isEqualTo("https://github.com/Project-Lumen-OS/lumen-os/releases/download/speech-packs-1/" + l.code + "-" + p.name());
                assertThat(l.pack.addresses(p).get(1)).matches("https://huggingface\\.co/[\\w-]+/[\\w.-]+/resolve/[0-9a-f]{40}/[\\w./-]+");
                assertThat(p.sha256()).matches("[0-9a-f]{64}");
            }
        }
    }

    /** Whoever gets the app reads whose work the recogniser and the languages are. */
    @Test
    void theNoticeNamesWhatIsInThePackage() throws Exception {
        String notice = Files.readString(ROOT.resolve("apps/speech/NOTICE"));
        assertThat(Files.readString(ROOT.resolve("apps/speech/assets/licenses/NOTICE.txt"))).isEqualTo(notice);
        String[] row = Files.readString(ROOT.resolve("inputs.lock")).lines().filter(l -> l.startsWith("speech-sherpa-onnx\t")).findFirst().orElseThrow().split("\t");
        assertThat(notice).contains(row[7]);
        assertThat(notice).contains(row[3]);
        for (Language l : Language.values()) assertWithMessage(l.name()).that(notice).contains(l.pack.addresses(l.pack.parts().get(0)).get(1).replaceAll("/resolve/([0-9a-f]+)/.*", ", commit $1"));
    }
}
