// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.voice;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.List;
import java.util.PriorityQueue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** What the projector does when the words come one after the other, as a recogniser gives them out: the last one often after the key has gone up. */
final class CommandInTimeTest {
    private record Due(long at, int order, Runnable what) implements Comparable<Due> {
        @Override public int compareTo(Due o) { return at != o.at ? Long.compare(at, o.at) : Integer.compare(order, o.order); }
    }

    private final PriorityQueue<Due> due = new PriorityQueue<>();
    private long now;
    private int order;
    /** What was done, with the time of it. */
    private final List<String> done = new ArrayList<>();

    private final SpeechTurn turn = new SpeechTurn(new SpeechTurn.Recognizer() {
        @Override public void listen(String language, boolean offline, int silenceMs) { }
        @Override public void stop() { }
        @Override public void cancel() { }
        @Override public void close() { }
        @Override public void askPack(String language) { }
        @Override public boolean getPack(String language) { return false; }
    }, new SpeechTurn.Clock() {
        @Override public long now() { return now; }
        @Override public void after(long ms, Runnable r) { due.add(new Due(now + ms, order++, r)); }
        @Override public void drop(Runnable r) { due.removeIf(d -> d.what == r); }
    }, new SpeechTurn.Listener() {
        @Override public void onListening() { }
        @Override public void onLevel(float rmsDb) { }
        @Override public void onPartial(String text) { }
        @Override public void onText(String text) { done.add(Commands.parse(text) + " at " + now); }
        @Override public void onEnd(SpeechTurn.End why) { done.add(why + " at " + now); }
        @Override public long settled(String text) { return Commands.settled(text); }
        @Override public boolean unfinished(String text) { return Commands.unfinished(text); }
    });

    private void at(long ms, Runnable what) { due.add(new Due(ms, order++, what)); }

    /** Plays "1000 words | 1500 up | 1900 = the final words": what is shown when, the key, and the final text. */
    private List<String> play(String script) {
        at(0, () -> turn.start("ru-RU", true));
        at(0, () -> turn.pack("ru-RU", SpeechTurn.Pack.READY));
        for (String step : script.split("\\|")) {
            String[] s = step.trim().split(" ", 2);
            String what = s[1];
            at(Long.parseLong(s[0]), what.equals("up") ? turn::release : what.startsWith("=") ? () -> turn.heard(what.substring(1).trim()) : () -> turn.partial(what));
        }
        while (!due.isEmpty()) {
            Due d = due.poll();
            now = d.at;
            d.what.run();
        }
        return done;
    }

    /** The key goes up while the last word is still on its way: the final text decides, however long the words before it have stood. */
    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {
            "1000 выключи через один | 1500 up | 1700 выключи через один час | 1900 = выключи через один час; TIMER[60] at 1900",
            "1000 выключи через два с половиной | 1500 up | 1900 = выключи через два с половиной часа; TIMER[150] at 1900",
            "1000 таймер сна на два | 1800 up | 2100 = таймер сна на два часа; TIMER[120] at 2100",
            "1000 громкость двадцать | 1450 up | 1900 = громкость двадцать пять; VOLUME_SET[25] at 1900",
            "1000 яркость семьдесят | 1450 up | 1900 = яркость семьдесят пять; LIGHT_SET[75] at 1900",
            "1000 останови | 1450 up | 1600 останови таймер | 1900 = останови таймер; TIMER_OFF at 1900",
            "1000 перемотай назад на одну | 1450 up | 1900 = перемотай назад на одну минуту; BACK[60] at 1900",
            "1000 яркость | 1450 up | 1900 = яркость на максимум; LIGHT_SET(%)[100] at 1900",
            "1000 play | 1450 up | 1900 = play home alone; SEARCH(home alone) at 1900",
            "1000 таймер сна | 1450 up | 1900 = таймер сна на час; TIMER[60] at 1900",
            "1000 выключи проектор | 1450 up | 1900 = выключи проектор через полчаса; TIMER[30] at 1900"})
    void afterTheReleaseTheFinalTextDecides(String script, String did) { assertThat(play(script)).containsExactly(did); }

    /** Somebody who holds the key and thinks in the middle of a sentence has not said it yet. */
    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {
            "1000 выключи через один | 5000 выключи через один час | 5500 up | 5700 = выключи через один час; TIMER[60] at 5700",
            "1000 громкость двадцать | 4000 громкость двадцать пять | 6000 up | 6100 = громкость двадцать пять; VOLUME_SET[25] at 6100",
            "1000 яркость | 4000 яркость пять | 6000 up | 6100 = яркость пять; LIGHT_SET[5] at 6100",
            "1000 перемотай вперед | 4000 перемотай вперед на минуту | 6000 up | 6100 = перемотай вперед на минуту; FORWARD[60] at 6100",
            "1000 стоп | 4000 стоп таймер | 6000 up | 6100 = останови таймер; TIMER_OFF at 6100",
            "1000 home | 4000 home alone | 6000 up | 6100 = home alone; UNKNOWN at 6100",
            "1000 таймер сна | 4000 таймер сна на час | 6000 up | 6100 = таймер сна на час; TIMER[60] at 6100",
            "1000 turn up | 4000 turn up the brightness | 6000 up | 6100 = turn up the brightness; LIGHT_UP[1] at 6100",
            "1000 настройки звука | 4000 up | 4100 = настройки звука; SECTION(sound) at 4100"})
    void aHeldKeyWaitsForTheRestOfTheSentence(String script, String did) { assertThat(play(script)).containsExactly(did); }

    /** What nothing can follow does not wait. */
    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {
            "1000 сделай погромче | 5000 up; VOLUME_UP[2] at 1700",
            "1000 тише | 1500 up | 3000 = тише; VOLUME_DOWN[2] at 1700",
            "1000 громче | 1500 up | 1600 = громче; VOLUME_UP[2] at 1600",
            "1000 выключи звук | 5000 up; MUTE at 1700",
            "1000 make it louder | 5000 up; VOLUME_UP[2] at 1700"})
    void louderAndQuieterDoNotWait(String script, String did) { assertThat(play(script)).containsExactly(did); }

    /** A recogniser may end by itself in a pause: the key decides, and what comes after the pause belongs to the sentence. */
    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {
            "1000 выключи через один | 2500 = выключи через один | 4000 час | 4500 up | 4700 = час; TIMER[60] at 4700",
            "1000 громкость двадцать | 2500 = громкость двадцать | 6000 up | 6100 =; VOLUME_SET[20] at 6100",
            "1000 громче | 1200 = громче | 6000 up; VOLUME_UP[2] at 1200"})
    void aPauseIsNotTheEndOfTheSentence(String script, String did) { assertThat(play(script)).containsExactly(did); }

    /** Without a final text the last words count, but not a number that may go on. */
    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {
            "1000 режим кино | 1500 up | 1900 =; CHOICE(picture.mode=movie/cinema/filmmaker) at 1900",
            "1000 hdmi 2 | 1500 up | 1900 =; INPUT[2] at 1900",
            "1000 найди форсаж 9 | 1500 up | 1900 =; SEARCH(форсаж 9) at 1900",
            "1000 громкость двадцать | 1500 up | 1900 =; SILENCE at 1900",
            "1000 таймер на двадцать | 1500 up | 1900 =; SILENCE at 1900",
            "1000 перемотай вперед на десять | 1500 up | 1900 =; SILENCE at 1900",
            "1000 выключи проектор | 1500 up | 1900 =; SILENCE at 1900",
            "1000 останови | 1500 up | 1900 =; SILENCE at 1900",
            "1000 stop | 1500 up | 1900 =; SILENCE at 1900",
            "1000 выключи через час | 1500 up | 1900 =; SILENCE at 1900"})
    void theLastWordsAreOnlyTheFallback(String script, String did) { assertThat(play(script)).containsExactly(did); }

    /** Whatever follows one of these, it is no other command. */
    @Test
    void nothingChangesWhatIsDoneAtOnce() {
        for (String said : List.of("громче", "сделай погромче", "делай тише", "немного тише", "намного громче", "выключи звук", "без звука", "make it louder", "a bit quieter", "mute", "mute the sound")) {
            assertWithMessage(said).that(Commands.settled(said)).isEqualTo(Commands.SETTLED_MS);
            for (String more : List.of("на двадцать", "до 50", "на 10 процентов", "через час", "таймер", "яркость", "музыку", "на ютубе", "to 20", "a bit", "the brightness", "in 5 minutes")) {
                assertWithMessage(said + " " + more).that(List.of(Commands.parse(said).kind, CommandKind.UNKNOWN, CommandKind.SECTION, CommandKind.YOUTUBE)).contains(Commands.parse(said + " " + more).kind);
            }
        }
    }

    /** Something followed the finished words and was lost: nobody knows what, so the words before it are no command any more. */
    @Test void whatWasLostTakesTheWordsBeforeItAway() {
        assertThat(play("1000 выключи проектор | 2500 = выключи проектор | 3500 через час | 4000 up | 4400 =").toString()).startsWith("[SILENCE");
    }
}
