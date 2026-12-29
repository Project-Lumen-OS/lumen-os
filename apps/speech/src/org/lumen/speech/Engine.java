// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.speech;

import com.k2fsa.sherpa.onnx.OnlineRecognizer;
import com.k2fsa.sherpa.onnx.OnlineStream;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** The recogniser of one language in memory, about 100 MB. One thread at a time. */
final class Engine implements AutoCloseable {
    /** How much a hinted word counts more. Measured with spoken commands: with 2.5 other words became commands. */
    private static final float HINT_SCORE = 1.5f;
    /** Two of the four cores: the film that plays needs the others. */
    private static final int THREADS = 2;
    static final String VOCABULARY = "pieces.txt";

    final Language language;
    private final OnlineRecognizer recogniser;

    /** {@code pack}: the directory with the whole pack of {@code language}. */
    Engine(Language language, File pack) throws IOException {
        this.language = language;
        OnlineRecognizer.Files f = new OnlineRecognizer.Files();
        f.encoder = path(pack, Pack.ENCODER);
        f.decoder = path(pack, Pack.DECODER);
        f.joiner = path(pack, Pack.JOINER);
        f.tokens = path(pack, Pack.TOKENS);
        File words = new File(pack, VOCABULARY);
        Files.write(words.toPath(), Vocabulary.lines(Files.readAllBytes(new File(pack, Pack.PIECES).toPath())).getBytes(StandardCharsets.UTF_8));
        f.vocabulary = words.getPath();
        try {
            recogniser = new OnlineRecognizer(f, THREADS, HINT_SCORE);
        } catch (RuntimeException e) {
            throw new IOException("the recogniser of " + language, e);
        }
    }

    private static String path(File pack, String name) { return new File(pack, name).getPath(); }

    /** A turn of its own, to be closed before the engine. */
    final class Hearing implements Turn.Decoder, AutoCloseable {
        private final OnlineStream stream;

        Hearing(String hints) { stream = recogniser.stream(hints); }

        @Override public void sound(float[] samples) { stream.sound(samples, Turn.RATE); }

        @Override public String text() {
            while (recogniser.ready(stream)) recogniser.step(stream);
            return recogniser.text(stream);
        }

        @Override public void end() { stream.end(); }

        @Override public void close() { stream.close(); }
    }

    @Override public void close() { recogniser.close(); }
}
