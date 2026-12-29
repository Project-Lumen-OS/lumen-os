// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.voice;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** What the projector understands by itself. */
final class CommandsTest {
    private static void means(String said, String command) { assertWithMessage(said).that(Commands.parse(said).toString()).isEqualTo(command); }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Сделай погромче | VOLUME_UP[2]",
            "сделай намного громче | VOLUME_UP[5]",
            "Тише, пожалуйста | VOLUME_DOWN[2]",
            "громкость 30 | VOLUME_SET[30]",
            "Поставь громкость на 50% | VOLUME_SET[50]",
            "volume 20 percent | VOLUME_SET[20]",
            "выключи звук | MUTE",
            "включи звук | UNMUTE",
            "пауза | PAUSE",
            "Продолжи | PLAY",
            "следующая серия | NEXT",
            "предыдущий трек | PREVIOUS",
            "на главную | HOME",
            "Сделай автофокус | AUTOFOCUS",
            "выровняй картинку | KEYSTONE",
            "настройки звука | SECTION(sound)",
            "режим изображения | SECTION(picture)",
            "открой настройки | SETTINGS",
            "настрой яркость | SECTION(lamp)",
            "Который час? | TIME",
            "открой ютуб | OPEN_APP(ютуб)",
            "Запусти Кинопоиск | OPEN_APP(кинопоиск)",
            "open netflix | OPEN_APP(netflix)",
            "включи вк видео | OPEN_APP(вк видео)[1]",
            "найди интерстеллар | SEARCH(интерстеллар)",
            "хочу посмотреть Кухню | SEARCH(кухню)",
            "найди котиков на ютубе | YOUTUBE(котиков)",
            "ютуб лофай музыка | YOUTUBE(лофай музыка)",
            "play lofi on youtube | YOUTUBE(lofi)",
            "Люмен, расскажи анекдот | UNKNOWN",
            "какая погода завтра | UNKNOWN",
            "открой тв-каналы | OPEN_APP(тв каналы)",
            "включи IPTV | OPEN_APP(iptv)[1]",
            "' ' | UNKNOWN",
            "громкость 300 | VOLUME_SET[100]",
            "люмен найди источники света | SECTION(input)",
            "открой источник | OPEN_APP(источник)"})
    void whatWasSaidIsACommand(String said, String command) { means(said, command); }

    /** One recogniser writes digits and "HDMI", another one writes every word out. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "громкость тридцать пять | VOLUME_SET[35]",
            "поставь громкость на пятьдесят процентов | VOLUME_SET[50]",
            "set volume to thirty per cent | VOLUME_SET[30]",
            "громкость сто двадцать | VOLUME_SET[100]",
            "громкость на максимум | VOLUME_SET[100]",
            "Переключи на HDMI 2 | INPUT[2]",
            "переключи на аш ди эм ай два | INPUT[2]",
            "эйч ди эм ай один | INPUT[1]",
            "hdmi1 | INPUT[1]",
            "второй вход | INPUT[2]",
            "вход номер | UNKNOWN",
            "switch to h d m i two | INPUT[2]",
            "switch to h d m i too | INPUT[2]",
            "открой hdmi 3 | INPUT[3]",
            "выбери hdmi | SECTION(input)",
            "переключи проектор на hdmi 2 | INPUT[2]",
            "switch the projector to hdmi 1 | INPUT[1]",
            "найди hdmi 2 | SEARCH(hdmi 2)"})
    void numbersAndInputsInAnyWriting(String said, String command) { means(said, command); }

    /** The word and the number are plain in every language, what to do with them is not: the list of the inputs asks. */
    @ParameterizedTest
    @ValueSource(strings = {"wechsle zu hdmi 1", "öffne hdmi 2", "hdmi 2 öffnen", "abre hdmi 1", "passe sur hdmi 1", "przełącz na hdmi 2", "hdmi 1 aç", "перемкни на hdmi 1", "切换到 hdmi 1", "выключи hdmi 1", "отключи hdmi 2"})
    void anInputInAnotherLanguageOpensTheList(String said) { means(said, "SECTION(input)"); }

    /** A volume that is to be reached is no step. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "убавь громкость до 20 | VOLUME_SET[20]",
            "прибавь звук до пятидесяти процентов | VOLUME_SET[50]",
            "turn the volume down to 30 | VOLUME_SET[30]",
            "убавь громкость | VOLUME_DOWN[2]",
            "turn the volume down | VOLUME_DOWN[2]",
            "выключить звук | MUTE",
            "включить звук | UNMUTE",
            "silence | MUTE"})
    void theVolume(String said, String command) { means(said, command); }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "сделай ярче | LIGHT_UP[1]",
            "намного ярче | LIGHT_UP[3]",
            "прибавь яркость | LIGHT_UP[1]",
            "make it brighter | LIGHT_UP[1]",
            "убавь яркость | LIGHT_DOWN[1]",
            "сделай намного темнее | LIGHT_DOWN[3]",
            "turn the brightness down | LIGHT_DOWN[1]",
            "яркость семь | LIGHT_SET[7]",
            "яркость на 40 процентов | LIGHT_SET(%)[40]",
            "set the brightness to 80% | LIGHT_SET(%)[80]",
            "яркость на максимум | LIGHT_SET(%)[100]",
            "set brightness to maximum | LIGHT_SET(%)[100]",
            "минимальная яркость | LIGHT_SET(%)",
            "режим кино | CHOICE(picture.mode=movie/cinema/filmmaker)",
            "включи спортивный режим | CHOICE(picture.mode=sport)",
            "movie mode | CHOICE(picture.mode=movie/cinema/filmmaker)",
            "switch to standard mode | CHOICE(picture.mode=standard)",
            "режим музыка | CHOICE(sound.mode=music)",
            "режим звука кино | CHOICE(sound.mode=movie)",
            "music sound mode | CHOICE(sound.mode=music)",
            "включи игровой режим | CHOICE(game.mode=on)",
            "turn off game mode | CHOICE(game.mode=off)",
            "выключи сглаживание | CHOICE(picture.memc=off)",
            "включи блютуз | SECTION(bluetooth)"})
    void thePictureTheLightAndTheSound(String said, String command) { means(said, command); }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "таймер сна на 45 минут | TIMER[45]",
            "выключи через полчаса | TIMER[30]",
            "выключи проектор через час | TIMER[60]",
            "выключись через полтора часа | TIMER[90]",
            "таймер на один час двадцать минут | TIMER[80]",
            "поставь таймер на 20 | TIMER[20]",
            "turn off in half an hour | TIMER[30]",
            "sleep timer one hour | TIMER[60]",
            "turn off the projector in ten minutes | TIMER[10]",
            "выключи через час двадцать | TIMER[80]",
            "turn off in 1 hour and 10 | TIMER[70]",
            "выключи через одну минуту | TIMER[1]",
            "таймер на 5 | TIMER[5]",
            "таймер на 4 | SCREEN(settings.sleep_timer)",
            "выключи через один | SCREEN(settings.sleep_timer)",
            "turn off in two | SCREEN(settings.sleep_timer)",
            "стоп таймер | TIMER_OFF",
            "отмотай назад на 10 секунд | BACK[10]",
            "выключить проектор | SLEEP",
            "таймер сна | SCREEN(settings.sleep_timer)",
            "отмени таймер | TIMER_OFF",
            "cancel the sleep timer | TIMER_OFF",
            "сколько осталось до выключения | TIMER_LEFT",
            "выключи проектор | SLEEP",
            "выключи проекта | SLEEP",
            "turn off the projector | SLEEP",
            "перемотай вперед на десять секунд | FORWARD[10]",
            "перемотай назад на 2 минуты | BACK[120]",
            "перемотай вперёд | FORWARD[30]",
            "skip forward ten seconds | FORWARD[10]",
            "rewind | BACK[30]",
            "rewind 20 | BACK[20]",
            "что сейчас играет | PLAYING",
            "Что это за песня? | PLAYING",
            "what's playing | PLAYING"})
    void theTimerTheSleepAndTheFilm(String said, String command) { means(said, command); }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "какое сегодня число | DATE",
            "what day is it | DATE",
            "какая погода | WEATHER",
            "what's the weather like | WEATHER",
            "что ты умеешь | HELP",
            "покажи последние приложения | SCREEN(settings.recents)",
            "трансляция экрана | SCREEN(settings.casting)",
            "включи заставку | SCREEN(settings.screensaver_now)"})
    void questionsAndScreens(String said, String command) { means(said, command); }

    /** The names of films have the words of commands in them. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "найди фокус | SEARCH(фокус)",
            "найди один дома | SEARCH(один дома)",
            "включи один дома | OPEN_APP(один дома)[1]",
            "хочу посмотреть тише воды | SEARCH(тише воды)",
            "rewind the future | UNKNOWN",
            "найди двенадцать стульев на ютубе | YOUTUBE(двенадцать стульев)",
            "play twelve monkeys | SEARCH(twelve monkeys)",
            "включи звонок | OPEN_APP(звонок)[1]",
            "включи заставу | OPEN_APP(заставу)[1]",
            "включи блюз | OPEN_APP(блюз)[1]",
            "turn on game night | OPEN_APP(game night)[1]",
            "какая природа | UNKNOWN",
            "go hope | UNKNOWN",
            "выключи звонок | UNKNOWN",
            "silence of the lambs | UNKNOWN",
            "home alone | UNKNOWN"})
    void theNameOfAFilmStaysAsItWasSaid(String said, String command) { means(said, command); }

    /** As the recogniser that runs on the projector wrote them down in a measurement. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "делай погромче | VOLUME_UP[2]",
            "делай ярче | LIGHT_UP[1]",
            "делай автофокус | AUTOFOCUS",
            "сделая автофокус | AUTOFOCUS",
            "выровни картинку | KEYSTONE",
            "вырвни картинку | KEYSTONE",
            "наплавную | HOME",
            "открыли настройки | SETTINGS",
            "то сейчас играет | PLAYING",
            "все сейчас играет | PLAYING",
            "включи блютус | SECTION(bluetooth)",
            "следующая серии и | NEXT",
            "покажи последнее приложение | SCREEN(settings.recents)",
            "перемотая вперед на десять секунд | FORWARD[10]",
            "переключи наш диэм май два | INPUT[2]",
            "переключи на аш ди эммай два | INPUT[2]",
            "переключи наш ди май два | INPUT[2]",
            "switched h d m i two | INPUT[2]",
            "switch to hd am i too | INPUT[2]",
            "turned the brightness down | LIGHT_DOWN[1]",
            "focused the picture | AUTOFOCUS",
            "movie mood | CHOICE(picture.mode=movie/cinema/filmmaker)",
            "выключи зук | MUTE",
            "лежим кино | CHOICE(picture.mode=movie/cinema/filmmaker)",
            "ялкасть на максимум | LIGHT_SET(%)[100]",
            "включи игровой режем | CHOICE(game.mode=on)",
            "яркость на максиму | LIGHT_SET(%)[100]"})
    void almostACommandIsTheCommand(String said, String command) { means(said, command); }

    /** What is as close to two commands is none, a number is never guessed, and a short word is not another one. */
    @ParameterizedTest
    @ValueSource(strings = {"фаза", "сделай тирче", "сделай пиццу", "громкость", "таймер на 10 минут 20", "hdmi", "кино про войну и мир", "ключи звук", "ключизвук", "ключи защиту глаз", "turn of game mode"})
    void nothingIsGuessed(String said) {
        assertThat(NearMiss.of(Spoken.plain(Spoken.normalize(said)), Commands.USUAL, false, Commands::parse)).isNull();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "двадцать пять | 25",
            "сто | 100",
            "сто двадцать пять | 125",
            "one hundred twenty percent | 120 percent",
            "сто сто | 100 100",
            "двадцать десять | 20 10",
            "двадцать ноль | 20 0",
            "десять пять | 10 5",
            "пять двадцать | 5 20",
            "ноль | 0",
            "поставь на семь сейчас | поставь на 7 сейчас",
            "аш ди эм ай | hdmi",
            "наш дом | наш дом"})
    void numbersBecomeDigits(String said, String plain) { assertWithMessage(said).that(Spoken.plain(said)).isEqualTo(plain); }

    @Test
    void aNumberIsNeverTooLarge() {
        assertThat(Spoken.limited("1234")).isEqualTo(1234);
        assertThat(Spoken.limited("12345")).isEqualTo(9999);
        assertThat(Spoken.seconds("1 час 2 минуты 3 секунды")).isEqualTo(3723);
    }

    /** One letter of five, two of nine, three of twelve, four of twenty. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "abcd | abcx | false", "abcde | abcdx | true", "abcdefgh | abcdefxx | false", "abcdefghi | abcdefgxx | true", "abcdefghijk | abcdefghxxx | false", "abcdefghijkl | abcdefghixxx | true",
            "abcdefghijklmnopqrs | abcdefghijklmnoxxxx | false", "abcdefghijklmnopqrst | abcdefghijklmnopxxxx | true", "abcdefghijklmnopqrst | abcdefghijklmnoxxxxx | false"})
    void aLongerSentenceMayHaveMoreFaults(String usual, String said, boolean near) {
        assertThat(NearMiss.of(said, List.of(usual), false, u -> new Commands.Cmd(CommandKind.PAUSE, null, 0)) != null).isEqualTo(near);
    }

    /** Two ways to say one thing are no doubt, two things are. */
    @Test
    void onlyTwoThingsAreADoubt() {
        List<String> usual = List.of("abcdea", "abcdeb");
        assertThat(NearMiss.of("abcdex", usual, false, u -> new Commands.Cmd(CommandKind.PAUSE, null, 0)).kind).isEqualTo(CommandKind.PAUSE);
        assertThat(NearMiss.of("abcdex", usual, false, u -> new Commands.Cmd(CommandKind.PAUSE, u, 0))).isNull();
        assertWithMessage("nearly as close").that(NearMiss.of("abcdefghijkx", List.of("abcdefghijkl", "abcdefghijmn"), false, u -> new Commands.Cmd(CommandKind.PAUSE, u, 0))).isNull();
        assertWithMessage("far enough").that(NearMiss.of("abcdefghijkx", List.of("abcdefghijkl", "abcdefghimno"), false, u -> new Commands.Cmd(CommandKind.PAUSE, u, 0)).arg).isEqualTo("abcdefghijkl");
    }

    /** After "turn on" the words may be the name of a film: only the ends of long words may be different. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "включи abcde | true", "включи abcxy | true", "включи abxyz | false", "включи abcdef | false", "включи abcd | false", "включи abcde да | false", "включу abcde | true"})
    void aNameIsNoCommand(String said, boolean near) {
        assertThat(NearMiss.of(said, List.of("включи abcde"), true, u -> new Commands.Cmd(CommandKind.PAUSE, null, 0)) != null).isEqualTo(near);
        assertThat(NearMiss.of("on abcx", List.of("on abcd"), true, u -> new Commands.Cmd(CommandKind.PAUSE, null, 0))).isNull();
    }

    /** An app that is there is meant, and not a command that is almost called the same. */
    @Test
    void anAppGoesBeforeWhatIsAlmostACommand() {
        assertThat(Commands.parse("включи игровой режем", name -> name.equals("игровой режем")).toString()).isEqualTo("OPEN_APP(игровой режем)[1]");
        assertThat(Commands.parse("включи игровой режим", name -> true).toString()).isEqualTo("CHOICE(game.mode=on)");
        assertThat(Commands.parse("покажи последнее приложение", name -> true).toString()).isEqualTo("SCREEN(settings.recents)");
    }

    /** Protection for the eyes is only turned off in the menu, and no sentence that is only close to it says anything else. */
    @Test
    void theVoiceNeverTurnsTheEyeProtectionOff() {
        for (String said : new String[] {"выключи защиту глаз", "отключи защиту зрения", "turn off eye protection", "disable the eye protection", "выключи защиту глас"}) means(said, "EYE_OFF");
        means("включи защиту глаз", "EYE_ON");
        means("turn on eye protection", "EYE_ON");
    }

    /** Each of them is a command by the rules, and the one that turns the projector off is not among them. */
    @Test
    void theUsualSentencesAreCommands() {
        for (String u : Commands.USUAL) {
            CommandKind k = Commands.parse(u.replace("#", "2")).kind;
            assertWithMessage(u).that(k).isNoneOf(CommandKind.UNKNOWN, CommandKind.OPEN_APP, CommandKind.SEARCH, CommandKind.YOUTUBE, CommandKind.SLEEP);
        }
    }

    /** What the capsule offers is understood, and Lumen's recogniser is told of it. */
    @Test
    void whatIsOfferedWorks() {
        for (String language : new String[] {"ru", "en"}) {
            assertThat(Commands.examples(language)).isNotEmpty();
            for (String e : Commands.examples(language)) assertWithMessage(e).that(Commands.known(e)).isTrue();
        }
        assertThat(Commands.examples("de")).isEmpty();
        assertThat(Commands.hints()).containsAtLeast("сделай погромче", "переключи на аш ди эм ай", "ютуб", "громкость");
        for (String h : Commands.hints()) assertWithMessage(h).that(h).doesNotContain("#");
    }

    /** What is done while the key is still held: only what nothing can follow. The capsule shows all that the projector knows. */
    @Test
    void onlyWhatNothingCanFollowIsDoneBeforeTheKeyGoesUp() {
        assertThat(Commands.settled("Сделай погромче")).isEqualTo(Commands.SETTLED_MS);
        for (String said : new String[] {"громкость двадцать", "выключи через один час", "яркость", "яркость на максимум", "пауза", "стоп", "play", "home", "next", "hdmi 1", "режим кино", "настройки звука", "включи звук", "перемотай вперед",
                "turn up", "turn down", "прибавь громкость", "выключи проектор"}) {
            assertWithMessage(said).that(Commands.settled(said)).isLessThan(0L);
            assertWithMessage(said).that(Commands.known(said)).isTrue();
        }
        for (String said : new String[] {"найди", "открой ютуб", "включи вк", "котики на ютубе", "найди кино", "выровни картинку", "", "какой-то фильм"}) {
            assertWithMessage(said).that(Commands.settled(said)).isLessThan(0L);
            assertWithMessage(said).that(Commands.known(said)).isFalse();
        }
    }

    /** A number that may go on: "двадцать" and then "пять", or "минут". */
    @Test
    void aNumberAtTheEndMayGoOn() {
        for (String said : new String[] {"громкость двадцать", "яркость семь", "таймер на 20", "выключи через час двадцать", "перемотай вперед на десять", "перемотай назад на 5"}) assertWithMessage(said).that(Commands.unfinished(said)).isTrue();
        for (String said : new String[] {"громкость двадцать процентов", "яркость на максимум", "таймер на 20 минут", "перемотай вперед", "hdmi 2", "включи форсаж 9", "громче", ""}) assertWithMessage(said).that(Commands.unfinished(said)).isFalse();
    }
}
