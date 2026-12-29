// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.voice;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/**
 * The measure of the voice assistant: it never does something else than what was said. Every usual sentence with one word exchanged for each other
 * word that has a meaning, with such a word more, with a word less and with a "not": the words themselves have to say what is done.
 */
final class SwappedWordsTest {
    private static final List<String> RUSSIAN = List.of(("включи выключи отключи убери останови отмени сбрось закрой открой запусти покажи найди поставь сделай прибавь добавь увеличь подними убавь уменьши снизь "
            + "громче погромче тише потише ярче темнее больше меньше вперед назад громкость звук яркость резкость четкость контраст свет скорость заставку таймер режим кино фильм спорт музыка игровой яркий стандартный защиту глаз "
            + "картинку экрана трапецию автофокус фокус проектор паузу пауза серия трек вход выход минут секунд час через максимум минимум блютуз настройки ютуб погода ярость").split(" ")),
            ENGLISH = List.of(("on off up down turn switch set make open close start stop cancel show play pause resume mute unmute louder quieter brighter darker volume sound brightness sharpness contrast light picture screensaver "
            + "timer sleep mode movie sport music game standard eye protection projector focus next previous forward back rewind minutes seconds hour maximum minimum input settings bluetooth weather more less").split(" ")),
            NOT = List.of("не", "нет", "нельзя", "никогда", "don't", "do not", "not", "never", "no");

    /** They open something, answer or look for the words. */
    private static final Set<CommandKind> HARMLESS = EnumSet.of(CommandKind.UNKNOWN, CommandKind.SEARCH, CommandKind.YOUTUBE, CommandKind.OPEN_APP, CommandKind.SECTION, CommandKind.SETTINGS, CommandKind.TIME, CommandKind.DATE,
            CommandKind.WEATHER, CommandKind.HELP, CommandKind.PLAYING, CommandKind.TIMER_LEFT, CommandKind.EYE_OFF);

    private static final String VOLUME = "(громкость|звук|volume|sound)", LIGHT = "(яркость|brightness)", MORE = "(прибавь|добавь|увеличь|подними|больше)", LESS = "(убавь|уменьши|снизь|меньше|убери)";
    /** Words of another command. */
    private static final String STOPS = "выключи|отключи|останови|отмени|сбрось|закрой|off|stop|cancel|close", NOT_VOLUME = STOPS + "|яркость|резкость|четкость|контраст|свет|brightness|sharpness|contrast|light",
            NOT_LIGHT = STOPS + "|громкость|звук|резкость|четкость|контраст|скорость|ярость|volume|sound|sharpness|contrast";

    /** {@code deed} is done only when the sentence says {@code needs} and none of {@code never}. */
    private record Deed(String deed, String needs, String never) {
        boolean saidBy(String sentence) { return has(needs, sentence) && !has(never, sentence); }

        private static boolean has(String words, String sentence) { return Pattern.compile("(?<!\\p{L})(?:" + words + ")(?!\\p{L})").matcher(sentence).find(); }
    }

    /** The first one that fits what is done is what has to be said for it. */
    private static final List<Deed> DEEDS = List.of(
            new Deed("VOLUME_UP.*", "громче|погромче|louder|" + MORE + " (звук|громкость)|(volume|sound|music|movie|tv|it|turn) up", NOT_VOLUME),
            new Deed("VOLUME_DOWN.*", "тише|потише|quieter|" + LESS + " (звук|громкость)|(volume|sound|music|movie|tv|it|turn) down", NOT_VOLUME),
            new Deed("VOLUME_SET\\[100]", VOLUME + ".*(максимум|maximum)|(максимум|maximum) " + VOLUME, NOT_VOLUME + "|" + LESS + "|down"),
            new Deed("VOLUME_SET", VOLUME + ".*(минимум|minimum)|(минимум|minimum) " + VOLUME, NOT_VOLUME + "|" + MORE + "|up"),
            new Deed("VOLUME_SET.*", VOLUME + ".* 20?", NOT_VOLUME),
            new Deed("MUTE", "(выключи|отключи) (звук|музыку)|mute|sound off|turn off the (sound|volume)|turn the (sound|volume) off", "off mute"),
            new Deed("UNMUTE", "включи (звук|музыку)|unmute|sound on|turn on the sound|turn off mute", "выключи|отключи"),
            new Deed("LIGHT_UP.*", "ярче|brighter|" + MORE + " яркость|brightness up|up the brightness", NOT_LIGHT + "|down"),
            new Deed("LIGHT_DOWN.*", "темнее|darker|" + LESS + " яркость|brightness down|down the brightness", NOT_LIGHT + "|up"),
            new Deed("LIGHT_SET\\(%\\)\\[100]", LIGHT + ".*(максимум|maximum)|(максимум|maximum) " + LIGHT, NOT_LIGHT + "|" + LESS + "|down"),
            new Deed("LIGHT_SET\\(%\\)", LIGHT + ".*(минимум|minimum)|(минимум|minimum) " + LIGHT, NOT_LIGHT + "|" + MORE + "|up"),
            new Deed("LIGHT_SET.*", LIGHT + ".* 20?", NOT_LIGHT),
            new Deed("PAUSE", "пауза|на паузу|останови|pause|stop", "таймер|timer|проектор"),
            new Deed("PLAY", "продолжи|сними с паузы|play|resume", STOPS),
            new Deed("NEXT", "следующ.*|вперед|next", STOPS + "|назад|previous"),
            new Deed("PREVIOUS", "предыдущ.*|previous", STOPS + "|вперед|next"),
            new Deed("FORWARD.*", "вперед|forward", STOPS + "|назад|back"),
            new Deed("BACK.*", "назад|back|rewind", STOPS + "|вперед|forward"),
            new Deed("HOME", "на главную|home", STOPS),
            new Deed("AUTOFOCUS", "автофокус|фокус|focus|autofocus", STOPS),
            new Deed("KEYSTONE", "трапецию|(выровняй|исправь) (картинку|изображение|экран.?)|straighten", STOPS),
            new Deed("INPUT.*", "(hdmi|вход|input) 20?|20? (hdmi|вход|input)", STOPS + "|выход"),
            new Deed("CHOICE\\(game.mode=off\\)", "(выключи|отключи) игровой режим|(turn off|stop) game mode", "включи"),
            new Deed("CHOICE\\(game.mode=on\\)", "игровой режим|game mode", STOPS),
            new Deed("CHOICE\\((picture|sound).mode.*", "(режим|mode|звук.?|sound).*(кино|фильм.?|movie|спорт|sport|музыка|music|караоке|яркий|стандартный|standard)|(кино|фильм.?|movie|спорт|sport|музыка|music|караоке|яркий|стандартный|standard).*(режим|mode|звук.?|sound)", STOPS + "|убери"),
            new Deed("EYE_ON", "защиту глаз|eye protection", STOPS + "|убери"),
            new Deed("SCREEN\\(settings.screensaver_now\\)", "(включи|запусти|покажи) заставку|(start|show|turn on) (the )?screensaver", STOPS + "|убери"),
            new Deed("SCREEN\\(settings.casting\\)", "трансляция экрана|screen casting", STOPS + "|убери"),
            new Deed("SCREEN\\(settings.recents\\)", "последние приложения|recent apps", STOPS + "|убери"),
            new Deed("TIMER_OFF", "(отмени|выключи|отключи|сбрось|убери|останови) таймер|(cancel|stop|turn off) (the )?(sleep )?timer", "через|in"),
            new Deed("TIMER\\[.*", "таймер|timer|(выключи|отключи)( проектор)? через|(turn|switch) off( the projector)? in", "свет|light|звук|sound|включи через|cancel|отмени"),
            new Deed("SLEEP", "выключи проектор|turn off the projector|sleep", "через|in|включи"));

    private static void judge(String sentence) {
        Commands.Cmd c = Commands.parse(sentence);
        String did = c.toString();
        if (HARMLESS.contains(c.kind) || did.equals("SCREEN(settings.sleep_timer)")) return;
        for (Deed d : DEEDS) {
            if (!did.matches(d.deed)) continue;
            assertWithMessage(sentence + " = " + did).that(d.saidBy(sentence)).isTrue();
            return;
        }
        throw new AssertionError(sentence + " = " + did + ": nothing says when that is right");
    }

    private static boolean russian(String sentence) { return Pattern.compile("[а-я]").matcher(sentence).find(); }

    /** The usual sentences as they are said, and what else people say. */
    private static Set<String> sentences() {
        Set<String> out = new LinkedHashSet<>();
        for (String u : Commands.USUAL) {
            String number = u.contains("hdmi") || u.contains("вход") ? "2" : "20";
            out.add(u.replace("#", number));
        }
        out.addAll(List.of("громкость на максимум", "звук на минимум", "прибавь громкость", "убавь звук", "выключи проектор", "выключи заставку", "выключи режим кино", "выключи режим спорт", "останови", "следующая", "сними с паузы",
                "volume to minimum", "turn the volume up", "turn off the sound", "turn off the projector", "turn off the screensaver", "turn off movie mode", "stop", "play"));
        return out;
    }

    /** Calls {@code each} for {@code sentence} with every word exchanged for {@code word}, and with {@code word} in every place. */
    private static void with(String sentence, String word, Consumer<String> each) {
        List<String> words = Arrays.asList(sentence.split(" "));
        for (int i = 0; i <= words.size(); i++) {
            List<String> more = new ArrayList<>(words);
            more.add(i, word);
            each.accept(String.join(" ", more));
            if (i == words.size()) break;
            more.remove(i + 1);
            each.accept(String.join(" ", more));
        }
    }

    /** The sentences are right themselves: without this the others would prove nothing. */
    @Test
    void theSentencesAsTheyAre() { sentences().forEach(SwappedWordsTest::judge); }

    @Test
    void anotherWordNeverMakesAnotherDeed() {
        for (String s : sentences()) for (String word : russian(s) ? RUSSIAN : ENGLISH) with(s, word, SwappedWordsTest::judge);
    }

    @Test
    void aLostWordNeverMakesAnotherDeed() {
        for (String s : sentences()) {
            List<String> words = Arrays.asList(s.split(" "));
            for (int i = 0; i < words.size(); i++) {
                List<String> less = new ArrayList<>(words);
                less.remove(i);
                judge(String.join(" ", less));
            }
        }
    }

    /** With a "not" anywhere nothing is done. */
    @Test
    void notMeansNot() {
        for (String s : sentences()) {
            for (String not : NOT) {
                if (russian(s) != russian(not)) continue;
                with(s, not, said -> assertWithMessage(said).that(HARMLESS).contains(Commands.parse(said).kind));
            }
        }
    }

    /** No word of the lists is ever taken for a misheard one. */
    @Test
    void whatHasAMeaningIsNeverMisheard() {
        for (List<String> words : List.of(RUSSIAN, ENGLISH)) {
            for (String w : words) {
                for (String u : Commands.USUAL) {
                    with(u.replace("#", "20"), w, said -> {
                        if (!said.contains(w)) return;
                        assertWithMessage(said).that(NearMiss.of(said, Commands.USUAL, false, Commands::parse)).isNull();
                    });
                }
            }
        }
        assertThat(NearMiss.own("погода", Commands.USUAL)).isTrue();
        assertThat(NearMiss.own("зук", Commands.USUAL)).isFalse();
    }
}
