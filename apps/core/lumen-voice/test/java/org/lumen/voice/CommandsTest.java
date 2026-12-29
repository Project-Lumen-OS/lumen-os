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

    /** A time is the one that was said, in whatever order and form. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "выключи через минут двадцать | TIMER[20]",
            "выключи минут через двадцать | TIMER[20]",
            "таймер минут на сорок | TIMER[40]",
            "выключи через часа два | TIMER[120]",
            "выключи через два с половиной часа | TIMER[150]",
            "выключи через час с половиной | TIMER[90]",
            "выключи через полтора часа | TIMER[90]",
            "'выключи через 2,5 часа' | TIMER[150]",
            "'таймер на 1,5 часа' | TIMER[90]",
            "выключи через час и двадцать минут | TIMER[80]",
            "turn off in two and a half hours | TIMER[150]",
            "turn off in an hour and a half | TIMER[90]",
            "turn off in one and a half hours | TIMER[90]",
            "turn off in 2.5 hours | TIMER[150]",
            "turn off after 20 minutes | TIMER[20]",
            "turn off in an hour and 20 minutes | TIMER[80]",
            "таймер на 120 секунд | TIMER[2]",
            "перемотай вперед минут на пять | FORWARD[300]",
            "перемотай вперед секунд на тридцать | FORWARD[30]",
            "перемотай вперед на две с половиной минуты | FORWARD[150]",
            "перемотай назад на минуту тридцать | BACK[90]",
            "перемотай вперед на полминуты | FORWARD[30]",
            "перемотай вперед на полторы минуты | FORWARD[90]",
            "перемотай вперед на полчаса | FORWARD[1800]",
            "rewind one second | BACK[1]",
            "skip forward a minute and a half | FORWARD[90]",
            "skip forward half a minute | FORWARD[30]"})
    void aTimeIsReadAsAWhole(String said, String command) { means(said, command); }

    /** What is not understood completely is no time: the timer opens its page. */
    @ParameterizedTest
    @ValueSource(strings = {"выключи через несколько минут", "выключи через пару минут", "выключи через сорок с лишним минут", "выключи через пару часов", "выключи через четверть часа", "выключи через час-два",
            "выключи через два-три часа", "выключи через два с половиной", "таймер на 2 часа ночи", "таймер на 0 минут", "таймер на 30 секунд", "таймер на 10 минут 20", "выключи через 20 минут свет", "turn off in a few minutes",
            "turn off in a quarter of an hour", "turn off in a couple of hours", "turn off after 10", "sleep timer 20 to 30 minutes"})
    void aTimeThatIsNotClearOpensThePageOfTheTimer(String said) { means(said, "SCREEN(settings.sleep_timer)"); }

    /** ... and there is no jump. */
    @ParameterizedTest
    @ValueSource(strings = {"перемотай вперед на 2 серии", "перемотай вперед на несколько минут", "перемотай назад на пару минут", "перемотай вперед до 10 минуты", "перемотай вперед на 0 секунд", "skip forward a few minutes",
            "fast forward to 10 minutes", "rewind 2 episodes"})
    void aJumpThatIsNotClearIsNone(String said) { means(said, "UNKNOWN"); }

    /** Another word is another sentence, however close it sounds. */
    @ParameterizedTest
    @ValueSource(strings = {"резкость на максимум", "прибавь резкость", "поставь резкость на 20 процентов", "четкость на минимум", "контраст 20", "выключи свет через 20 минут", "выключи ютуб через 20 минут",
            "ярость 2", "ярость на максимум", "выход 2", "не ставь на паузу", "не выключай через 20 минут", "не выключай проектор", "don't turn off in 20 minutes", "do not turn off the projector", "не делай громче", "don't make it louder",
            "не выключай звук", "выключи автофокус", "отмени автофокус", "turn off autofocus", "отмени трапецию", "включили через 20 минут", "turn up the contrast", "turn up the bass", "turn the volume", "turn down the lights", "режиссер кино", "выключи звук через час",
            "mute in 5 minutes", "закрой настройки", "remind 20 seconds"})
    void anotherWordIsAnotherSentence(String said) { means(said, "UNKNOWN"); }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "громкость на минимум | VOLUME_SET",
            "звук на минимум | VOLUME_SET",
            "убавь звук до минимума | VOLUME_SET",
            "минимальная громкость | VOLUME_SET",
            "volume to minimum | VOLUME_SET",
            "turn the volume down to minimum | VOLUME_SET",
            "звук на максимум | VOLUME_SET[100]",
            "прибавь громкость до максимума | VOLUME_SET[100]",
            "set the volume to maximum | VOLUME_SET[100]",
            "убавь громкость на максимум | UNKNOWN",
            "увеличь громкость | VOLUME_UP[2]",
            "уменьши звук | VOLUME_DOWN[2]",
            "lower the volume | VOLUME_DOWN[2]",
            "turn up the music a bit | VOLUME_UP[2]",
            "volume down to 10 | VOLUME_SET[10]",
            "turn it down to 10 | VOLUME_SET[10]",
            "turn down the volume to 10 | VOLUME_SET[10]",
            "turn off the sound | MUTE",
            "turn on the sound | UNMUTE",
            "turn off mute | UNMUTE",
            "выключите звук | MUTE",
            "включай режим кино | CHOICE(picture.mode=movie/cinema/filmmaker)",
            "выключай через 20 минут | TIMER[20]",
            "выключи заставку | SECTION(row:settings.screensaver_delay)",
            "отключи заставку | SECTION(row:settings.screensaver_delay)",
            "turn off the screensaver | SECTION(row:settings.screensaver_delay)",
            "выключи режим кино | SECTION(picture)",
            "отключи режим кино | SECTION(picture)",
            "выключи режим спорт | SECTION(picture)",
            "turn off movie mode | SECTION(picture)",
            "выключи режим караоке | SECTION(sound)",
            "убавь яркость на максимум | SECTION(lamp)",
            "не трогай яркость | UNKNOWN",
            "включи фильм фокус | OPEN_APP(фильм фокус)[1]",
            "включи фильм тише | OPEN_APP(фильм тише)[1]",
            "включи не бойся | OPEN_APP(не бойся)[1]",
            "find don't look up | SEARCH(don t look up)",
            "фильм 9.5 | UNKNOWN"})
    void whatPeopleReallySay(String said, String command) { means(said, command); }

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
        assertThat(Spoken.seconds("123456 часов")).isEqualTo(9999 * 3600);
    }

    private static boolean near(String said, String usual) { return NearMiss.of(said, List.of(usual), false, u -> new Commands.Cmd(CommandKind.PAUSE, null, 0)) != null; }

    /** One word may be another one: by one letter, a long one by two behind the first, a short one by a lost letter, or by its end. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "word abc | word abx | false", "word abcd | word abcx | false", "word abcd | word abd | true", "word abc | word abcd | false", "word abcde | word abcdx | true", "word abcde | word xbcdx | false",
            "word abcdef | word xbcdex | false", "word abcdefg | word axcdefx | true", "word abcdefg | word xbcdefx | false", "word abcdefg | word xbxdefx | false", "word abcdef | word abcdxxx | true", "word abcdef | word abcdxxxx | false",
            "word abcde fghij | word abcdx fghix | false", "word abcde | word abcde x | false", "word abcde | abcdx | false", "abcde | abcdx | false", "abc abcde | abc abcdx | false", "abcde # | abcdx 2 | false",
            "word abcde # | word abcdx 2 | true", "word abcde # | word abcdx | false", "word abcde # | word abcdx 2 2 | false", "word abcde # | word abcdx 2.5 | false", "word abcde fghij | word fghij fghij | false"})
    void oneWordMayBeMisheard(String usual, String said, boolean near) { assertThat(near(said, usual)).isEqualTo(near); }

    /** Two ways to say one thing are no doubt, two things are. */
    @Test
    void onlyTwoThingsAreADoubt() {
        List<String> usual = List.of("word abcdea", "word abcdeb");
        assertThat(NearMiss.of("word abcdex", usual, false, u -> new Commands.Cmd(CommandKind.PAUSE, null, 0)).kind).isEqualTo(CommandKind.PAUSE);
        assertThat(NearMiss.of("word abcdex", usual, false, u -> new Commands.Cmd(CommandKind.PAUSE, u, 0))).isNull();
    }

    /** After "turn on" the words may be the name of a film: only the end of a long word may be different. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "включи abcxy | true", "включи abxyz | false", "включи abcdef | false", "включи abcd | false", "включи abcxy да | false"})
    void aNameIsNoCommand(String said, boolean near) {
        assertThat(NearMiss.of(said, List.of("включи abcde"), true, u -> new Commands.Cmd(CommandKind.PAUSE, null, 0)) != null).isEqualTo(near);
        assertThat(NearMiss.of("включи abcx", List.of("включи abcd"), true, u -> new Commands.Cmd(CommandKind.PAUSE, null, 0))).isNull();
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
        for (String said : new String[] {"найди", "открой ютуб", "включи вк", "котики на ютубе", "найди кино", "открыли настройки", "", "какой-то фильм"}) {
            assertWithMessage(said).that(Commands.settled(said)).isLessThan(0L);
            assertWithMessage(said).that(Commands.known(said)).isFalse();
        }
    }

    /** A number that may go on: "двадцать" and then "пять", or "минут". After "стоп" the timer may follow, after "выключи проектор" the time. */
    @Test
    void whatMayGoOnIsUnfinished() {
        for (String said : new String[] {"громкость двадцать", "яркость семь", "таймер на 20", "выключи через час двадцать", "перемотай вперед на десять", "перемотай назад на 5"}) assertWithMessage(said).that(Commands.unfinished(said)).isTrue();
        for (String said : new String[] {"выключи проектор", "останови", "стоп", "stop", "play", "home", "вперед", "выключи через час", "перемотай назад на минуту"}) assertWithMessage(said).that(Commands.unfinished(said)).isTrue();
        for (String said : new String[] {"пауза", "громкость двадцать процентов", "яркость на максимум", "таймер на 20 минут", "перемотай вперед", "hdmi 2", "включи форсаж 9", "громче", ""}) assertWithMessage(said).that(Commands.unfinished(said)).isFalse();
    }

    /** One word of the volume, the sound, the autofocus or the keystone is no command when the sentence is about something else, about another time, or a question. */
    @ParameterizedTest
    @ValueSource(strings = {
            "выключи звук кнопок", "отключить звук уведомлений", "выключи звук при включении", "mute the microphone", "mute notifications", "turn off the sound effects", "убавь звук кнопок",
            "сделай звук кнопок тише", "сделай голос помощника потише", "make the notifications quieter", "raise the sound bar", "сделай вентилятор потише", "вентилятор тише", "make the fan quieter",
            "почему стало тише", "звук тише чем обычно", "зачем ты сделал громче", "раньше было громче", "why is it quieter", "why did you turn it down", "why is the sound off", "почему фильм без звука",
            "is it on mute", "undo mute", "сделай тише в десять вечера", "сделай тише завтра", "после рекламы сделай громче", "выключи звук после фильма", "turn it down tonight", "turn off the sound at ten",
            "volume up at ten", "тише воды ниже травы", "тише едешь дальше будешь", "громче чем бомбы", "louder than words", "a quieter place", "mute swan", "ни громче ни тише", "сделай громче ой то есть тише",
            "сбросить трапецию", "сброс коррекции трапеции", "отменить коррекцию трапеции", "отмените коррекцию трапеции", "верни трапецию как была", "reset the keystone", "undo keystone", "remove keystone",
            "ручная коррекция трапеции", "включи ручную коррекцию трапеции", "настрой трапецию вручную", "настройки трапеции", "manual keystone", "auto keystone at power on", "keystone settings", "площадь трапеции",
            "отменить автофокус", "остановить автофокус", "undo autofocus", "автофокус отключен", "умный автофокус", "включи автофокус при включении", "autofocus at power on", "почему автофокус сбивается",
            "мягкость на максимум", "поставь мягкость на двадцать", "make it tighter", "turn it to three"})
    void aWordOfACommandIsNotTheCommand(String said) {
        assertWithMessage(said).that(Commands.parse(said).kind).isAnyOf(CommandKind.UNKNOWN, CommandKind.SEARCH, CommandKind.OPEN_APP, CommandKind.SECTION, CommandKind.SCREEN);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "сделай звук чуть потише | VOLUME_DOWN[2]", "сделай еще немного громче | VOLUME_UP[2]", "громче громче | VOLUME_UP[2]", "сделай фильм погромче | VOLUME_UP[2]", "убавь звук на ютубе | VOLUME_DOWN[2]",
            "убавь звук телевизора | VOLUME_DOWN[2]", "make the tv a bit louder | VOLUME_UP[2]", "turn it down a lot | VOLUME_DOWN[5]", "turn the music up | VOLUME_UP[2]", "a bit quieter | VOLUME_DOWN[2]", "volume up | VOLUME_UP[2]",
            "выключи звук фильма | MUTE", "заглуши | MUTE", "mute the tv | MUTE", "без звука | MUTE", "включи звук фильма | UNMUTE", "включи звук музыки | UNMUTE", "turn on the movie sound | UNMUTE",
            "звук кино | CHOICE(sound.mode=movie)", "автокоррекция | KEYSTONE", "включи автокоррекцию трапеции | KEYSTONE", "исправь трапецию | KEYSTONE", "fix the keystone | KEYSTONE", "auto keystone | KEYSTONE",
            "включи автофокус | AUTOFOCUS", "сфокусируй изображение | AUTOFOCUS", "наведи резкость | AUTOFOCUS", "run autofocus | AUTOFOCUS"})
    void theWholeSentenceIsTheCommand(String said, String command) { means(said, command); }

    /** Where only one word of a sentence has a meaning, or its verb fits an app too, a usual sentence that is almost the same goes first. After "открой" there is a name. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "set brightness to 20 persent | LIGHT_SET(%)[20]", "swich to hdmi 2 | INPUT[2]", "покажи последние приложеньи | SCREEN(settings.recents)", "открой настройка | OPEN_APP(настройка)"})
    void whenTheUsualSentenceGoesFirst(String said, String command) { means(said, command); }

    @Test
    void aSentenceThatEndsInItsMiddleIsUnfinished() {
        for (String said : List.of("убавь громкость до", "volume down to", "перемотай вперед на")) assertWithMessage(said).that(Commands.unfinished(said)).isTrue();
        assertThat(Commands.unfinished("убавь громкость")).isFalse();
    }

    /** The minutes behind an hour, when nobody says "minutes": from five to fifty nine. */
    @Test
    void theMinutesBehindAnHour() {
        assertThat(Spoken.seconds("1 час 5")).isEqualTo(65 * 60);
        assertThat(Spoken.seconds("1 час 59")).isEqualTo(119 * 60);
        assertThat(Spoken.seconds("1 час 4")).isEqualTo(0);
        assertThat(Spoken.seconds("1 час 60")).isEqualTo(0);
    }
}
