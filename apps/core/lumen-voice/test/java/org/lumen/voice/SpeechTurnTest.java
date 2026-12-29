// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.voice;

import static com.google.common.truth.Truth.assertThat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.lumen.voice.SpeechTurn.End;
import org.lumen.voice.SpeechTurn.Pack;

/** A turn of speaking over a recogniser that answers when the test says so. */
final class SpeechTurnTest {
    private static final String RU = "ru-RU";

    /** What the recogniser was told and what the listener heard, in the order it happened. */
    private final List<String> log = new ArrayList<>();
    private final Time time = new Time();
    private boolean broken;
    private boolean question = true;
    private long answerMs;

    private final SpeechTurn turn = new SpeechTurn(new SpeechTurn.Recognizer() {
        @Override public void listen(String language, boolean offline, int silenceMs) {
            if (broken) throw new IllegalStateException("no recogniser");
            log.add("listen " + language + (offline ? " offline " : " online ") + silenceMs);
        }

        @Override public void stop() { log.add("stop"); }

        @Override public void cancel() { log.add("cancel"); }

        @Override public void close() { log.add("close"); }

        @Override public long answerMs() { return answerMs > 0 ? answerMs : SpeechTurn.Recognizer.super.answerMs(); }

        @Override public void askPack(String language) { log.add("pack? " + language); }

        @Override public boolean getPack(String language) {
            log.add("get pack " + language);
            return question;
        }
    }, time, new SpeechTurn.Listener() {
        @Override public void onListening() { log.add("LISTENING"); }

        @Override public void onLevel(float rmsDb) { log.add("LEVEL " + rmsDb); }

        @Override public void onPartial(String text) { log.add("PARTIAL " + text); }

        @Override public void onText(String text) { log.add("TEXT " + text); }

        @Override public void onEnd(End why) { log.add("END " + why); }

        @Override public long settled(String text) { return text.startsWith("громче") ? 700 : text.equals("стоп") ? 0 : -1; }

        @Override public boolean unfinished(String text) { return text.endsWith("двадцать"); }
    });

    /** A clock that stands until the test moves it. */
    private static final class Time implements SpeechTurn.Clock {
        long now = 100_000;
        final List<Runnable> what = new ArrayList<>();
        final List<Long> when = new ArrayList<>();

        @Override public long now() { return now; }

        @Override public void after(long ms, Runnable r) {
            what.add(r);
            when.add(now + ms);
        }

        @Override public void drop(Runnable r) {
            for (int i = what.size() - 1; i >= 0; i--) if (what.get(i) == r) {
                what.remove(i);
                when.remove(i);
            }
        }

        void pass(long ms) {
            long end = now + ms;
            while (!what.isEmpty() && Collections.min(when) <= end) {
                int i = when.indexOf(Collections.min(when));
                now = when.remove(i);
                what.remove(i).run();
            }
            now = end;
        }
    }

    private List<String> heard() {
        List<String> l = new ArrayList<>(log);
        log.clear();
        return l;
    }

    /** A turn of a held key in a language whose pack is there. */
    private void hold() {
        turn.start(RU, true);
        turn.pack(RU, Pack.READY);
        log.clear();
    }

    @Test
    void aHeldKeyIsOneTurnUntilItsRelease() {
        turn.start(RU, true);
        assertThat(heard()).containsExactly("pack? ru-RU", "listen ru-RU offline 15000", "LISTENING").inOrder();
        turn.pack(RU, Pack.READY);
        turn.level(3f);
        turn.partial("открой");
        time.pass(2_000);
        turn.release();
        turn.heard("открой ютуб");
        assertThat(heard()).containsExactly("LEVEL 3.0", "PARTIAL открой", "stop", "TEXT открой ютуб").inOrder();
        assertThat(turn.active()).isFalse();
        time.pass(60_000);
        turn.failed(End.OTHER);                     // whatever comes now belongs to no turn
        turn.partial("ютуб");
        assertThat(heard()).isEmpty();
    }

    /** A whole command is done while the key is still held, as soon as nothing follows it. */
    @Test
    void aWholeCommandDoesNotWaitForTheKey() {
        hold();
        turn.partial("громче");
        time.pass(600);
        turn.partial("громче");                      // the same words again are nothing new
        time.pass(99);
        assertThat(turn.active()).isTrue();
        time.pass(1);
        assertThat(heard()).containsExactly("PARTIAL громче", "PARTIAL громче", "cancel", "TEXT громче").inOrder();
        assertThat(turn.active()).isFalse();
        turn.release();
        turn.heard("громче");
        assertThat(heard()).isEmpty();
    }

    @Test
    void wordsThatGoOnAreWaitedFor() {
        hold();
        turn.partial("громче");
        time.pass(699);
        turn.partial("включи громче воды");
        time.pass(5_000);
        assertThat(turn.active()).isTrue();
        turn.release();
        assertThat(heard()).containsExactly("PARTIAL громче", "PARTIAL включи громче воды", "stop").inOrder();
    }

    /** The final text decides after the release, and it may come before words like these have stood long enough. */
    @Test
    void afterTheReleaseTheFinalTextIsWaitedFor() {
        hold();
        turn.partial("громкость двадцать");
        time.pass(5_000);
        turn.release();
        turn.heard("громкость двадцать пять");
        assertThat(heard()).containsExactly("PARTIAL громкость двадцать", "stop", "TEXT громкость двадцать пять").inOrder();
        hold();
        turn.partial("громче");
        time.pass(650);
        turn.release();
        assertThat(heard()).containsExactly("PARTIAL громче", "stop").inOrder();
        time.pass(50);
        assertThat(heard()).containsExactly("cancel", "TEXT громче").inOrder();
        turn.heard("громче");
        time.pass(60_000);
        assertThat(heard()).isEmpty();
    }

    /** A recogniser that ends by itself in a pause has heard the beginning of the sentence. */
    @Test
    void whatWasHeardBeforeAPauseBelongsToTheSentence() {
        hold();
        turn.partial("таймер на");
        turn.heard("таймер на");
        assertThat(turn.active()).isTrue();
        time.pass(SpeechTurn.AGAIN_MS);
        turn.partial("двадцать");
        turn.partial("громче");
        turn.release();
        turn.heard("двадцать минут");
        assertThat(heard()).containsExactly("PARTIAL таймер на", "listen ru-RU offline 15000", "PARTIAL таймер на двадцать", "PARTIAL таймер на громче", "stop", "TEXT таймер на двадцать минут").inOrder();

        hold();
        turn.heard("пауза");
        turn.release();                              // before it listens again
        assertThat(heard()).containsExactly("cancel", "TEXT пауза").inOrder();

        hold();
        time.pass(2_000);
        turn.heard("пауза");
        time.pass(SpeechTurn.AGAIN_MS + 2_000);
        turn.failed(End.SILENCE);                    // nothing more, and the key is still held
        time.pass(SpeechTurn.AGAIN_MS);
        turn.release();
        turn.failed(End.SILENCE);
        assertThat(heard()).containsExactly("listen ru-RU offline 15000", "listen ru-RU offline 15000", "stop", "cancel", "TEXT пауза").inOrder();
    }

    /** It does not listen a second time: what it has heard waits for the key, but not for ever. */
    @Test
    void whatWasHeardIsNotLostWhenItDoesNotListenAgain() {
        for (boolean released : new boolean[] {true, false}) {
            hold();
            turn.heard("пауза");
            time.pass(SpeechTurn.AGAIN_MS + 100);
            turn.failed(End.SILENCE);
            log.clear();
            time.pass(SpeechTurn.HELD_MAX_MS - SpeechTurn.AGAIN_MS - 101);
            assertThat(heard()).isEmpty();
            if (released) turn.release();
            else time.pass(1);
            assertThat(heard()).containsExactly("cancel", "TEXT пауза").inOrder();
        }
        hold();
        time.pass(SpeechTurn.HELD_MAX_MS);
        turn.heard("пауза");                         // held for ever: that was the sentence
        assertThat(heard()).containsExactly("TEXT пауза");
    }

    /** The final text may come while the key is held: what nothing can follow is done then, and what was shown before it counts no more. */
    @Test
    void theFinalTextUnderAHeldKey() {
        hold();
        turn.partial("громче");
        turn.heard("включи громче");
        time.pass(5_000);
        assertThat(turn.active()).isTrue();
        turn.release();
        turn.failed(End.SILENCE);
        assertThat(heard()).containsExactly("PARTIAL громче", "listen ru-RU offline 15000", "stop", "cancel", "TEXT включи громче").inOrder();
        hold();
        turn.heard("стоп");
        assertThat(heard()).containsExactly("TEXT стоп");
    }

    /** Something followed the pause, and nobody knows what: half a sentence is none. */
    @Test
    void halfASentenceIsNone() {
        hold();
        turn.heard("таймер на один");
        time.pass(SpeechTurn.AGAIN_MS);
        turn.partial("ча");
        turn.release();
        log.clear();
        time.pass(SpeechTurn.ANSWER_MS);
        assertThat(heard()).containsExactly("cancel", "END SILENCE").inOrder();
        hold();
        turn.heard("таймер на один");
        time.pass(SpeechTurn.AGAIN_MS);
        turn.release();
        log.clear();
        turn.failed(End.NETWORK);
        assertThat(heard()).containsExactly("cancel", "END NETWORK").inOrder();
    }

    /** Words that may go on are no answer without the final text. */
    @Test
    void unfinishedWordsAreNoAnswer() {
        hold();
        turn.partial("громкость двадцать");
        turn.release();
        log.clear();
        turn.heard("");
        assertThat(heard()).containsExactly("cancel", "END SILENCE").inOrder();
    }

    /** The recogniser of Lumen may still come into memory when the key goes up. */
    @Test
    void aSlowRecogniserSaysHowLongItMayTake() {
        answerMs = SpeechTurn.OWN_ANSWER_MS;
        hold();
        time.pass(1_000);
        turn.release();
        time.pass(12_000);
        turn.partial("режим");
        turn.heard("режим кино");
        assertThat(heard()).containsExactly("stop", "PARTIAL режим", "TEXT режим кино").inOrder();
        hold();
        turn.release();
        time.pass(SpeechTurn.OWN_ANSWER_MS);
        assertThat(heard()).containsExactly("stop", "cancel", "END SILENCE").inOrder();
    }

    @Test
    void lumensRecogniserIsNamedToThoseWhomItHears() {
        assertThat(SpeechTurn.ownHears("ru")).isTrue();
        assertThat(SpeechTurn.ownHears("en")).isTrue();
        assertThat(SpeechTurn.ownHears("de")).isFalse();
    }

    /** Words that need no time to stand are done at once. */
    @Test
    void wordsMayBeWholeAtOnce() {
        hold();
        turn.partial("стоп");
        time.pass(0);
        assertThat(heard()).containsExactly("PARTIAL стоп", "cancel", "TEXT стоп").inOrder();
        hold();
        turn.partial("стоп");
        turn.release();                              // the release comes before the clock has told of it
        time.pass(0);
        assertThat(heard()).containsExactly("PARTIAL стоп", "stop", "cancel", "TEXT стоп").inOrder();
        SpeechTurn.Listener waits = new SpeechTurn.Listener() {
            @Override public void onListening() { }
            @Override public void onLevel(float rmsDb) { }
            @Override public void onPartial(String text) { }
            @Override public void onText(String text) { }
            @Override public void onEnd(End why) { }
        };
        assertThat(waits.settled("стоп")).isLessThan(0L);   // the search of Lumen Home: every word may be followed by another one
        assertThat(waits.unfinished("форсаж 9")).isFalse();
    }

    /** A tap has no key that goes up: there a silence ends the turn, as before. */
    @Test
    void aTapIsEndedByTheSilence() {
        turn.start(RU, false);
        turn.pack(RU, Pack.READY);
        log.clear();
        turn.partial("громче");
        time.pass(1_000);
        assertThat(heard()).containsExactly("PARTIAL громче");
        assertThat(turn.active()).isTrue();
    }

    /** The key pressed again before the answer: the first turn is over, and nothing of it reaches the second. */
    @Test
    void aSecondTurnTakesThePlaceOfTheFirst() {
        hold();
        time.pass(3_000);
        turn.release();
        time.pass(1_000);
        log.clear();
        turn.start(RU, true);
        assertThat(heard()).containsExactly("cancel", "listen ru-RU offline 15000", "LISTENING").inOrder();
        time.pass(6_500);                            // the first one would have waited until now for its answer
        assertThat(turn.active()).isTrue();
        assertThat(heard()).isEmpty();

        turn.cancel();
        turn.start("en-US", true);
        time.pass(100);
        turn.failed(End.SILENCE);                    // waits for the answer about the pack
        time.pass(100);
        turn.start("en-US", true);
        log.clear();
        time.pass(5_000);
        assertThat(turn.active()).isTrue();
        assertThat(heard()).isEmpty();
    }

    @Test
    void closeEndsTheTurnAndLetsGoOfTheRecogniser() {
        hold();
        turn.close();
        assertThat(heard()).containsExactly("cancel", "close").inOrder();
        assertThat(turn.active()).isFalse();
    }

    @Test
    void aTapEndsOnAShortSilence() {
        turn.start(RU, false);
        assertThat(heard()).contains("listen ru-RU offline 1500");
        turn.pack(RU, Pack.READY);
        time.pass(5_000);
        turn.failed(End.SILENCE);
        assertThat(heard()).containsExactly("cancel", "END SILENCE").inOrder();
    }

    @Test
    void aRecogniserThatGivesUpWhileTheKeyIsHeldListensAgain() {
        hold();
        time.pass(5_000);
        turn.failed(End.SILENCE);
        assertThat(heard()).isEmpty();
        time.pass(300);
        assertThat(heard()).containsExactly("listen ru-RU offline 15000");
        turn.release();
        turn.failed(End.SILENCE);
        assertThat(heard()).containsExactly("stop", "cancel", "END SILENCE").inOrder();
    }

    @Test
    void theReleaseBetweenTwoTriesEndsTheTurnAtOnce() {
        hold();
        time.pass(5_000);
        turn.failed(End.SILENCE);
        turn.release();
        assertThat(heard()).containsExactly("cancel", "END SILENCE").inOrder();
        time.pass(60_000);
        assertThat(heard()).isEmpty();
    }

    @Test
    void aKeyThatIsHeldForEverDoesNotListenForEver() {
        hold();
        for (int i = 0; i < 20 && turn.active(); i++) {
            time.pass(4_000);
            turn.failed(End.SILENCE);
            time.pass(300);
        }
        assertThat(turn.active()).isFalse();
        assertThat(time.now).isLessThan(100_000 + 40_000);
        assertThat(heard()).contains("END SILENCE");

        hold();
        time.pass(SpeechTurn.HELD_MAX_MS - 1);
        turn.failed(End.SILENCE);
        assertThat(turn.active()).isTrue();
        turn.cancel();
        hold();
        time.pass(SpeechTurn.HELD_MAX_MS);
        turn.failed(End.SILENCE);
        assertThat(turn.active()).isFalse();
    }

    /** Whoever gives up so soon has not listened: asking again would not help. */
    @Test
    void aRecogniserThatGivesUpAtOnceIsNotAskedAgain() {
        hold();
        time.pass(SpeechTurn.QUICK_MS);
        turn.failed(End.SILENCE);
        assertThat(heard()).containsExactly("cancel", "END SILENCE").inOrder();
        hold();
        time.pass(SpeechTurn.QUICK_MS + 1);
        turn.failed(End.SILENCE);
        assertThat(turn.active()).isTrue();
    }

    @Test
    void noAnswerAfterTheReleaseIsSilence() {
        hold();
        time.pass(3_000);
        turn.release();
        time.pass(6_900);
        assertThat(heard()).containsExactly("stop");
        time.pass(200);
        assertThat(heard()).containsExactly("cancel", "END SILENCE").inOrder();
    }

    @Test
    void theLastPartialWordsCountWhenThereIsNoFinalText() {
        hold();
        turn.partial("громче");
        turn.release();
        turn.heard(null);
        assertThat(heard()).contains("TEXT громче");
        hold();                                      // but never those of the turn before
        turn.release();
        turn.heard(" ");
        assertThat(heard()).contains("END SILENCE");
    }

    @Test
    void aLanguageWithoutAnOfflinePackIsHeardOnlineAndStaysSo() {
        hold();
        turn.failed(End.LANGUAGE);
        assertThat(heard()).containsExactly("listen ru-RU online 15000");
        turn.heard("пауза");
        turn.start(RU, true);
        assertThat(heard()).contains("listen ru-RU online 15000");
        turn.start("en-US", true);                   // another language starts offline
        assertThat(heard()).contains("listen en-US offline 15000");
    }

    @Test
    void aMissingPackEndsTheTurnAndCanBeFetched() {
        turn.start(RU, true);
        log.clear();
        turn.pack(RU, Pack.MISSING);
        assertThat(heard()).containsExactly("cancel", "END LANGUAGE").inOrder();
        assertThat(turn.getPack()).isTrue();
        assertThat(heard()).containsExactly("get pack ru-RU");
        turn.start(RU, true);                        // asked again until it is there
        assertThat(heard()).contains("pack? ru-RU");
        turn.pack(RU, Pack.PENDING);
        assertThat(turn.getPack()).isFalse();        // on its way: nothing more to ask for
        assertThat(heard()).doesNotContain("get pack ru-RU");
        turn.start(RU, true);
        turn.pack(RU, Pack.READY);
        assertThat(turn.active()).isTrue();
        turn.cancel();
        log.clear();
        turn.start(RU, true);
        assertThat(heard()).doesNotContain("pack? ru-RU");
    }

    /** Google's recogniser without the pack: error 13, then "no match" at once online. */
    @Test
    void nothingHeardAtOnceWaitsForTheAnswerAboutThePack() {
        turn.start(RU, true);
        turn.failed(End.LANGUAGE);
        time.pass(100);
        turn.failed(End.SILENCE);
        log.clear();
        time.pass(200);
        assertThat(heard()).isEmpty();
        turn.pack(RU, Pack.MISSING);
        assertThat(heard()).containsExactly("cancel", "END LANGUAGE").inOrder();
    }

    /** The same for a language that is refused online too, however late that comes. */
    @Test
    void aRefusedLanguageWaitsForTheAnswerAboutThePack() {
        turn.start(RU, true);
        turn.failed(End.LANGUAGE);
        time.pass(5_000);
        log.clear();
        turn.failed(End.LANGUAGE);
        assertThat(heard()).isEmpty();
        turn.pack(RU, Pack.READY);
        assertThat(heard()).containsExactly("cancel", "END LANGUAGE").inOrder();
    }

    /** With a pack that is there, or not needed, nothing heard is nothing heard. */
    @Test
    void theAnswerAboutThePackSaysWhatTheSilenceWas() {
        turn.start(RU, true);
        turn.failed(End.SILENCE);
        log.clear();
        turn.pack(RU, Pack.READY);
        assertThat(heard()).containsExactly("cancel", "END SILENCE").inOrder();
        turn.start("zh-CN", true);
        turn.failed(End.SILENCE);
        log.clear();
        turn.pack("zh-CN", Pack.UNLISTED);
        assertThat(heard()).containsExactly("cancel", "END LANGUAGE").inOrder();
    }

    @Test
    void aPackThatCameIsUsed() {
        turn.start(RU, true);
        turn.failed(End.LANGUAGE);
        turn.pack(RU, Pack.MISSING);
        log.clear();
        turn.start(RU, true);
        assertThat(heard()).contains("listen ru-RU online 15000");
        turn.pack(RU, Pack.READY);
        turn.release();
        turn.heard("пауза");
        log.clear();
        turn.start(RU, true);
        assertThat(heard()).containsExactly("listen ru-RU offline 15000", "LISTENING").inOrder();
    }

    @Test
    void withoutAnAnswerAboutThePackTheSilenceCounts() {
        turn.start(RU, true);
        time.pass(100);
        turn.failed(End.SILENCE);
        time.pass(1_600);
        assertThat(heard()).contains("END SILENCE");
        turn.pack(RU, Pack.MISSING);                 // too late for this turn, not for the next
        assertThat(heard()).isEmpty();
        turn.start(RU, true);
        assertThat(heard()).contains("pack? ru-RU");
    }

    /** zh-CN is cmn-Hans-CN in Google's lists: such a language is heard, only a refusal says that it is not. */
    @Test
    void aLanguageThatIsNotNamedIsLeftToTheRecogniser() {
        turn.start("zh-CN", true);
        turn.pack("zh-CN", Pack.UNLISTED);
        assertThat(turn.active()).isTrue();
        turn.release();
        turn.heard("打开");
        assertThat(heard()).contains("TEXT 打开");
        turn.start("zh-CN", true);
        time.pass(100);
        turn.failed(End.SILENCE);
        assertThat(heard()).contains("END LANGUAGE");
    }

    @Test
    void aLanguageRefusedOnlineTooIsTheEnd() {
        hold();
        turn.failed(End.LANGUAGE);
        turn.failed(End.LANGUAGE);
        assertThat(heard()).contains("END LANGUAGE");
        assertThat(turn.pack()).isEqualTo(Pack.READY);
    }

    @Test
    void aRecogniserThatWentAwayIsLetGo() {
        hold();
        turn.failed(End.GONE);
        assertThat(heard()).containsExactly("close", "cancel", "END GONE").inOrder();
        turn.failed(End.GONE);                       // also between the turns
        assertThat(heard()).containsExactly("close");
    }

    @Test
    void aRecogniserThatDoesNotStartEndsTheTurn() {
        broken = true;
        turn.start(RU, true);
        assertThat(heard()).containsAtLeast("close", "END START").inOrder();
        assertThat(turn.active()).isFalse();
        broken = false;
        turn.start(RU, true);
        assertThat(turn.active()).isTrue();
    }

    @Test
    void aCancelledTurnSaysNothing() {
        hold();
        turn.partial("гром");
        turn.cancel();
        turn.heard("громче");
        time.pass(60_000);
        assertThat(heard()).containsExactly("PARTIAL гром", "cancel").inOrder();
    }

    // ------------------------------------------------------------------ the rules of the data

    @Test
    void theRecogniserIsTheNamedOneNeverTheAssistantApp() {
        String google = "com.google.android.tts/com.google.android.apps.speech.tts.googletts.service.GoogleTTSRecognitionService";
        String katniss = "com.google.android.katniss/com.google.android.voiceinteraction.GsaVoiceInteractionService", other = "org.example/.Hear";
        assertThat(SpeechTurn.recognizer(other, Arrays.asList(google, other))).isEqualTo(other);
        assertThat(SpeechTurn.recognizer("gone/.Service", Arrays.asList(katniss, google))).isEqualTo(google);
        assertThat(SpeechTurn.recognizer(katniss, Arrays.asList(katniss, google))).isEqualTo(google);
        assertThat(SpeechTurn.recognizer(null, Arrays.asList(google))).isEqualTo(google);
        assertThat(SpeechTurn.recognizer(katniss, Arrays.asList(katniss))).isNull();
        String own = "org.lumen.speech/org.lumen.speech.SpeechService";
        assertThat(SpeechTurn.recognizer(null, Arrays.asList(own, katniss))).isEqualTo(own);
        assertThat(SpeechTurn.recognizer(null, Arrays.asList(own, google))).isEqualTo(google);     // somebody has installed that one
        assertThat(SpeechTurn.recognizer(own, Arrays.asList(own, google))).isEqualTo(google);
        assertThat(SpeechTurn.recognizer(own, Arrays.asList(own))).isEqualTo(own);
        assertThat(SpeechTurn.recognizer("gone/.Service", Collections.emptyList())).isNull();
    }

    @Test
    void theTextIsLookedForInTheWholeAnswer() {
        List<Object> none = Collections.emptyList();
        assertThat(SpeechTurn.text(Arrays.asList("", "ютуб", "ютюб"), none)).isEqualTo("ютуб");
        assertThat(SpeechTurn.text(null, Arrays.asList(1f, new float[] {1f}, Arrays.asList(7, " "), new String[] {null, "кино"}))).isEqualTo("кино");
        assertThat(SpeechTurn.text(Collections.emptyList(), Arrays.asList("a text that is no list", null))).isNull();
    }

    @Test
    void thePackComesFromTheRecognisersLists() {
        List<String> no = Collections.emptyList(), ru = Arrays.asList("en-US", "ru-ru");
        assertThat(SpeechTurn.pack(RU, ru, no, no, no)).isEqualTo(Pack.READY);
        assertThat(SpeechTurn.pack(RU, no, no, ru, ru)).isEqualTo(Pack.READY);
        assertThat(SpeechTurn.pack(RU, no, ru, no, ru)).isEqualTo(Pack.PENDING);
        assertThat(SpeechTurn.pack(RU, no, null, no, ru)).isEqualTo(Pack.MISSING);
        assertThat(SpeechTurn.pack("zh-CN", no, no, no, Arrays.asList("cmn-Hans-CN"))).isEqualTo(Pack.UNLISTED);
    }
}
