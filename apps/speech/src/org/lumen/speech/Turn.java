// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.speech;

import java.util.Locale;

/**
 * One turn of speaking, from the first sound to the text: the words so far whenever they change, how loud it is, and the end by itself when
 * somebody has said something and is silent then. It counts the sound and not the clock, so a projector that is slow at first loses
 * nothing. One thread. Plain Java.
 */
final class Turn {
    /** The recogniser. */
    interface Decoder {
        /** Sound of {@link #RATE} between -1 and 1. */
        void sound(float[] samples);

        /** The words in all that was heard until now. */
        String text();

        /** No more sound comes: {@link #text} is the last answer after it. */
        void end();
    }

    interface Listener {
        void onLevel(float db);

        /** The first words are there. */
        void onSpeech();

        void onPartial(String text);
    }

    static final int RATE = 16_000;
    /** The model hears the first and the last sound of a word only with some silence around it. */
    static final int BEFORE = RATE * 3 / 10, AFTER = RATE * 8 / 10;
    /** So long somebody may think before the first word. */
    static final int FIRST_WORD_MS = 6_000;
    /** What a loud voice near the microphone is for {@link Listener#onLevel}, whose scale goes from -2 to 10. */
    private static final float LOUD_DB = 34;

    private final Decoder decoder;
    private final Listener listener;
    private final boolean capitals;
    private final long silence, first;
    private String last = "";
    /** Samples until now, and when the last new word came. */
    private long heard, changed;

    /** {@code silenceMs}: how long a silence after the last word ends the turn. */
    Turn(Decoder decoder, boolean capitals, int silenceMs, Listener listener) {
        this.decoder = decoder;
        this.listener = listener;
        this.capitals = capitals;
        silence = samples(silenceMs);
        first = samples(Math.max(silenceMs, FIRST_WORD_MS));
        decoder.sound(new float[BEFORE]);
    }

    private static long samples(int ms) { return (long) ms * RATE / 1000; }

    /** More sound. False: the turn is over, {@link #end} has its text. */
    boolean sound(float[] samples) {
        listener.onLevel(level(samples));
        decoder.sound(samples);
        heard += samples.length;
        String now = words();
        if (!now.equals(last)) {
            if (last.isEmpty()) listener.onSpeech();
            last = now;
            changed = heard;
            listener.onPartial(now);
        }
        return heard - changed < (last.isEmpty() ? first : silence);
    }

    /** Nothing more is said: the whole text, empty for none. */
    String end() {
        decoder.sound(new float[AFTER]);
        decoder.end();
        String all = words();
        return all.isEmpty() ? last : all;
    }

    private String words() {
        String t = decoder.text().trim();
        return capitals ? t.toLowerCase(Locale.ROOT) : t;
    }

    static float level(float[] samples) {
        double sum = 0;
        for (float s : samples) sum += s * s;
        double db = sum == 0 ? -100 : 10 * Math.log10(sum / samples.length);
        return (float) Math.max(-2, Math.min(10, db + LOUD_DB));
    }
}
