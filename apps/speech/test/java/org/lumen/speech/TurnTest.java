// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.speech;

import static com.google.common.truth.Truth.assertThat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

/** A turn over a recogniser that hears what the test says. */
final class TurnTest {
    private static final int TENTH = Turn.RATE / 10;

    private final List<String> log = new ArrayList<>();
    private String text = "", late = null;
    private int samples, levels;

    private final Turn.Decoder decoder = new Turn.Decoder() {
        @Override public void sound(float[] s) { samples += s.length; }
        @Override public String text() { return text; }
        @Override public void end() {
            log.add("end");
            if (late != null) text = late;
        }
    };

    private final Turn.Listener listener = new Turn.Listener() {
        @Override public void onLevel(float db) { levels++; }
        @Override public void onSpeech() { log.add("speech"); }
        @Override public void onPartial(String t) { log.add(t); }
    };

    private Turn turn(boolean capitals, int silence) { return new Turn(decoder, capitals, silence, listener); }

    /** So many tenths of a second go on, or less when the turn ends. */
    private static int goesOn(Turn t, int tenths) {
        for (int i = 1; i <= tenths; i++) if (!t.sound(new float[TENTH])) return i;
        return -1;
    }

    @Test
    void theWordsAreToldWhenTheyChange() {
        Turn t = turn(false, 1_500);
        assertThat(samples).isEqualTo(Turn.BEFORE);
        goesOn(t, 2);
        text = " открой";
        goesOn(t, 2);
        text = " открой ютуб";
        goesOn(t, 1);
        assertThat(log).containsExactly("speech", "открой", "открой ютуб").inOrder();
        assertThat(levels).isEqualTo(5);
        late = " открой ютуб найди";
        assertThat(t.end()).isEqualTo("открой ютуб найди");
        assertThat(samples).isEqualTo(Turn.BEFORE + 5 * TENTH + Turn.AFTER);
        assertThat(log).containsExactly("speech", "открой", "открой ютуб", "end").inOrder();
    }

    /** After the last new word, not after the first one. */
    @Test
    void aSilenceEndsTheTurn() {
        Turn t = turn(false, 1_500);
        text = "раз";
        assertThat(goesOn(t, 14)).isEqualTo(-1);
        text = "раз два";
        assertThat(goesOn(t, 100)).isEqualTo(16);
        assertThat(t.end()).isEqualTo("раз два");
    }

    @Test
    void theFirstWordHasMoreTime() {
        assertThat(goesOn(turn(false, 1_500), 1_000)).isEqualTo(Turn.FIRST_WORD_MS / 100);
        assertThat(goesOn(turn(false, 15_000), 1_000)).isEqualTo(150);
        assertThat(turn(false, 1_500).end()).isEmpty();
    }

    @Test
    void aModelOfCapitalLettersIsReadInSmallOnes() {
        Turn t = turn(true, 1_500);
        text = "OPEN YOUTUBE";
        goesOn(t, 1);
        assertThat(log).containsExactly("speech", "open youtube").inOrder();
        text = "";                                   // the last answer is empty: what was shown counts
        assertThat(t.end()).isEqualTo("open youtube");
    }

    @Test
    void theLevelStaysOnTheScale() {
        float[] s = new float[100];
        assertThat(Turn.level(s)).isEqualTo(-2f);
        Arrays.fill(s, 1f);
        assertThat(Turn.level(s)).isEqualTo(10f);
        Arrays.fill(s, 0.1f);
        assertThat(Turn.level(s)).isEqualTo(10f);
        Arrays.fill(s, -0.03f);
        assertThat(Turn.level(s)).isWithin(0.1f).of(3.5f);
    }
}
