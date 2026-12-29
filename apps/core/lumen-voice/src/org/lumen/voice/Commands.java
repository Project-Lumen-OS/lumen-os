// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.voice;

import static org.lumen.voice.Spoken.U;

import org.lumen.menu.FeatureId;
import org.lumen.menu.MenuRequest;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The voice assistant: the commands the projector understands by itself, offline and at once, in Russian and English. Plain Java.
 * {@link #RULES} say what a sentence means. A sentence that none of them knows is held against {@link #USUAL} commands, so one
 * that was heard a little wrong is done all the same. Anything else goes to Lumen Home search. What is not clear is asked or left, never guessed.
 */
public final class Commands {
    /**
     * One parsed command. {@code arg}: app name, search text or place of the menu; {@code n}: steps, percent, port, seconds or minutes;
     * {@code row}: the row of the menu it is about, and {@code values}: the options that it means, the first one that the projector has counts.
     */
    public static final class Cmd {
        public final CommandKind kind;
        public final String arg;
        public final int n;
        final FeatureId row;
        final List<String> values;

        Cmd(CommandKind kind, String arg, int n) { this(kind, arg, n, null, List.of()); }

        private Cmd(CommandKind kind, String arg, int n, FeatureId row, List<String> values) {
            this.kind = kind;
            this.arg = arg;
            this.n = n;
            this.row = row;
            this.values = values;
        }

        /** The option of {@code row} that is one of {@code values}. */
        static Cmd choice(FeatureId row, String... values) { return new Cmd(CommandKind.CHOICE, null, 0, row, List.of(values)); }

        static Cmd screen(FeatureId row) { return new Cmd(CommandKind.SCREEN, null, 0, row, List.of()); }

        @Override public String toString() {
            return kind + (row != null ? "(" + row + (values.isEmpty() ? "" : "=" + String.join("/", values)) + ")" : arg != null ? "(" + arg + ")" : "") + (n != 0 ? "[" + n + "]" : "");
        }
    }

    /** The places of the menu that the commands open (lumen-menu MenuSpec, "input": the Source key). */
    public static final String SEC_SOUND = "sound", SEC_PICTURE = "picture", SEC_LAMP = "lamp", SEC_INPUT = "input", SEC_BLUETOOTH = "bluetooth",
            SEC_SCREENSAVER = MenuRequest.ROW + FeatureId.SETTINGS_SCREENSAVER_DELAY.id;

    /** So long a command that nothing can follow stands before it is done while the key is held. */
    static final long SETTLED_MS = 700;
    /** Fewer minutes than this have to be said with their unit: "turn off in one" was an hour more often than a minute. The menu begins there too. */
    private static final int BARE_MINUTES = 5;
    /** The arg of LIGHT_SET: its number is a part of the whole. */
    static final String PERCENT = "%";
    /** What "rewind" means without a number, in seconds. */
    private static final int SOME_SECONDS = 30;

    private Commands() {}

    /** What may be said, and the command that it is ({@code cmd} gets the words and the match); null: it is none after all. */
    private record Rule(boolean plain, Pattern said, BiFunction<String, Matcher, Cmd> cmd) {
        /** For words with numbers and HDMI in one form ({@link Spoken#plain}). */
        Rule(String said, BiFunction<String, Matcher, Cmd> cmd) { this(true, Pattern.compile(said, U), cmd); }

        Rule(String said, CommandKind kind) { this(said, (t, m) -> new Cmd(kind, null, 0)); }

        /** A place of the menu. */
        Rule(String said, String section) { this(said, (t, m) -> new Cmd(CommandKind.SECTION, section, 0)); }

        /** The rest of the words is what the command is about, as they were said. */
        Rule(String said, CommandKind kind, int n) { this(false, Pattern.compile(said, U), (t, m) -> new Cmd(kind, m.group(1).trim(), n)); }
    }

    private static final Pattern MUCH = Pattern.compile("(намного|гораздо|сильно|much|a lot)", U);

    private static int steps(String t) { return MUCH.matcher(t).find() ? 5 : 2; }

    private static int number(Matcher m) { return Math.min(100, Spoken.limited(m.group(1))); }

    private static final String PUT = "сделай|поставь|установи|включи|настрой|set|put", MORE = "прибавь|добавь|увеличь|подними|raise|increase", LESS = "убавь|уменьши|снизь|lower|decrease|reduce";
    private static final String SET = "^(?:(?:" + PUT + ") )?(?:the )?", TO = "(?: на| в| до| to| at)?", PER_CENT = " ?(%|процент\\w*|percent)?";
    /** Words that count anywhere in a sentence, but not in the name of something that is looked for. */
    private static final String ANYWHERE = "^(?!(?:найди|найти|поищи|поиск|хочу посмотреть|хочу смотреть|посмотреть|открой|запусти|search|find|play|open|launch|i want to watch) "
            + "|(?:включи|покажи|turn on|show|watch) (?:me )?(?:the )?(?:фильм|сериал|мультфильм|movie|film|series)\\b).*?";
    /** What starts the autofocus and the keystone. "Manual", "at power on" and "reset" are in none of their sentences. */
    private static final String DO = "сделай|включи|запусти|выполни|наведи|настрой|подстрой|поправь|исправь|проверь|run|start|do|fix|correct|turn on";
    /** Whose sound it is, when it is that of the film. */
    private static final String OF_IT = "(?: (?:фильма?|кино|видео|музыки|телевизора|проектора|на ютубе))?";
    private static final String LITTLE = "(?:(?:еще|чуть|немного|немножко|намного|гораздо|сильно) )*", BIT = "(?: a (?:bit|little|lot))?";

    /** The volume one way: "сделай звук чуть потише", "убавь громкость", "make it a bit quieter", "turn the music down". */
    private static String louder(String ru, String verbs, String en, String way) {
        String it = "(?:звук|громкость|музыку|фильм|видео|телевизор|проектор)", the = "(?:it|the (?:volume|sound|music|tv|movie))";
        return "^(?:(?:с?делай |давай )?" + LITTLE + "(?:" + it + " )?" + LITTLE + "(?:по)?" + ru + "(?: (?:по)?" + ru + ")*(?: " + it + ")?" + OF_IT
                + "|(?:" + verbs + ") " + LITTLE + "(?:the )?" + VOLUME + "(?: немного| чуть чуть| сильно)?" + OF_IT + BIT
                + "|(?:make " + the + " )?(?:a (?:bit|little|lot) |much )?" + en + "(?: please)?|(?:the )?(?:volume|sound) " + way + BIT + "|turn " + the + " " + way + BIT + "|turn " + way + "(?: the (?:volume|sound|music|tv|movie))?" + BIT + ")$";
    }
    /** Said in front of a command or in it, it is none. "Don't" has lost its apostrophe here. */
    private static final Pattern NOT = Pattern.compile("\\b(?:не|нет|нельзя|никогда|хватит|перестань|прекрати|not|no|never|dont|\\w+n t)\\b", U);
    /** Not now, but in a while: only the timer can do that. */
    private static final Pattern LATER = Pattern.compile("\\bчерез (?:\\d|час|пол|минут|секунд|пар|неск)|\\bin (?:\\d|half|an? (?:hour|minute|few|couple))", U);
    private static final String LIGHT = "(?:яркость|brightness)", PICTURE = "(?: изображения| картинки| экрана| of the picture)?", VOLUME = "(?:громкость|звук|volume|sound)";
    private static final String MOST = "максимум\\w*|максимальн\\w*|полн(?:ую|ая)|maximum|max|full", LEAST = "минимум\\w*|минимальн\\w*|minimum|min";
    private static final String OFF = "^(?:выключи|отключи|убери|останови|turn off|switch off|disable|stop) (?:the )?";
    private static final String ON = "^(?:(?:включи|включить|поставь|сделай|переключи(?:сь)?(?: на)?|давай|хочу|turn on|switch to|switch on|set|use) )?(?:the )?";

    /** The first one that fits is the command. */
    private static final List<Rule> RULES = new ArrayList<>();

    private static void rule(String said, BiFunction<String, Matcher, Cmd> cmd) { RULES.add(new Rule(said, cmd)); }

    private static void rule(String said, CommandKind kind) { RULES.add(new Rule(said, kind)); }

    private static void rule(String said, FeatureId row, String... values) { rule(said, (t, m) -> values.length == 0 ? Cmd.screen(row) : Cmd.choice(row, values)); }

    /** A mode by its name: "режим X", "X режим", "X mode", with a verb before it or without. {@code about}: what is said when it is not the picture. */
    private static void mode(FeatureId row, String about, String words, String... values) {
        String named = about.isEmpty() ? "(?:режим(?: изображения| картинки)? (?:" + words + ")|(?:" + words + ") (?:режим|(?:picture )?mo(?:de|od))|(?:picture )?mode (?:" + words + "))$"
                : "(?:(?:режим )?" + about + " (?:режим )?(?:" + words + ")|(?:" + words + ") " + about + "(?: mode)?|(?:режим|mode) (?:" + words + ") " + about + ")$";
        rule(ON + named, row, values);
        RULES.add(new Rule(OFF + named, row == FeatureId.SOUND_MODE ? SEC_SOUND : SEC_PICTURE));   // without this one there is another one: the menu asks which
    }

    /** "The volume to the maximum", "maximum volume": {@code way} are the verbs that lead there, for "turn down to the maximum" is neither. */
    private static void end(String what, String way, String up, String words, CommandKind kind, String arg, int n) {
        rule("^(?:(?:" + PUT + "|turn|" + way + ") )?(?:the )?" + what + "(?: " + up + ")?(?: на| до| to)?(?: the)? (?:" + words + ")$|^(?:(?:" + PUT + ") )?(?:" + words + ") " + what + "$", (t, m) -> new Cmd(kind, arg, n));
    }

    static {
        // the light and the eyes: before the rules with a loose "brightness"
        rule("^(?:включи|включить|поставь|turn on|enable) (?:режим )?(?:защит\\w* (?:глаз|глас|зрения)|(?:the )?eye (?:protection|care|guard))$", CommandKind.EYE_ON);
        rule("^(?:выключи|отключи|убери|сними|turn off|disable) (?:режим )?(?:защит\\w* (?:глаз|глас|зрения)|(?:the )?eye (?:protection|care|guard))$", CommandKind.EYE_OFF);
        rule(SET + LIGHT + PICTURE + TO + " (\\d+)" + PER_CENT + "$", (t, m) -> new Cmd(CommandKind.LIGHT_SET, m.group(2) == null ? null : PERCENT, number(m)));
        end(LIGHT + PICTURE, MORE, "up", MOST, CommandKind.LIGHT_SET, PERCENT, 100);
        end(LIGHT + PICTURE, LESS, "down", LEAST, CommandKind.LIGHT_SET, PERCENT, 0);
        rule("^(?:(?:с?делай )?(?:намного |гораздо |чуть |немного )?(?:по)?ярче|(?:прибавь|увеличь|добавь|подними|больше) (?:яркост\\w*|света)|(?:make it )?(?:much |a bit )?brighter|(?:increase|raise) (?:the )?brightness|"
                + "(?:turn )?(?:the )?brightness up|turn up the brightness)$", (t, m) -> new Cmd(CommandKind.LIGHT_UP, null, steps(t) > 2 ? 3 : 1));
        rule("^(?:(?:с?делай )?(?:намного |гораздо |чуть |немного )?(?:по)?(?:темнее|тусклее)|(?:убавь|уменьши|убери|снизь|меньше) (?:яркост\\w*|света)|(?:make it )?(?:much |a bit )?(?:darker|dimmer)|"
                + "(?:decrease|reduce|lower) (?:the )?brightness|(?:turn )?(?:the )?brightness down|turn down the brightness)$", (t, m) -> new Cmd(CommandKind.LIGHT_DOWN, null, steps(t) > 2 ? 3 : 1));
        // volume
        rule(SET + VOLUME + "(?: на| в| to| at)? (\\d+)" + PER_CENT + "$", (t, m) -> new Cmd(CommandKind.VOLUME_SET, null, number(m)));
        end(VOLUME, MORE, "up", MOST, CommandKind.VOLUME_SET, null, 100);
        end(VOLUME, LESS, "down", LEAST, CommandKind.VOLUME_SET, null, 0);
        rule("^(?=.*\\b(?:up|down|" + MORE + "|" + LESS + "|" + VOLUME + ")\\b)(?:(?:turn|" + MORE + "|" + LESS + ") )?(?:(?:up|down) )?(?:the )?(?:it|" + VOLUME + ")(?: up| down)? (?:до|to) (\\d+)" + PER_CENT + "$", (t, m) -> new Cmd(CommandKind.VOLUME_SET, null, number(m)));
        // whole sentences: what is said beside them is about another sound, another time, or a question ("why is it quieter")
        rule("^(?:(?:включи|верни) (?:звук|музыку)" + OF_IT + "|unmute|sound on|turn on the (?:movie |music )?sound|turn the sound on|turn off mute)$", CommandKind.UNMUTE);
        rule("^(?:(?:выключи|отключи) (?:весь )?(?:звук|музыку)" + OF_IT + "|заглуши(?: звук" + OF_IT + "| все)?|без звука|sound off|turn off the (?:sound|volume)|turn the (?:sound|volume) off|"
                + "mute(?: it| (?:the )?(?:sound|volume|tv|music|movie))?|silence)$", CommandKind.MUTE);
        rule(louder("громче", MORE, "louder", "up"), (t, m) -> new Cmd(CommandKind.VOLUME_UP, null, steps(t)));
        rule(louder("тише", LESS, "quieter", "down"), (t, m) -> new Cmd(CommandKind.VOLUME_DOWN, null, steps(t)));
        // media
        rule("^(пауза|поставь на паузу|на паузу|останови|стоп|pause|stop)$", CommandKind.PAUSE);
        rule("^(продолжи|продолжить|играй|воспроизведи|сними с паузы|play|resume|continue)$", CommandKind.PLAY);
        rule("^(следующ\\w*|дальше|вперед|next)( сери[яюи]| трек| видео| песня| канал| episode| track| video| song)?(?: и)?$", CommandKind.NEXT);
        rule("^(предыдущ\\w*|назад к предыдущ\\w*|previous)( сери[яюи]| трек| видео| песня| канал| episode| track| video| song)?(?: и)?$", CommandKind.PREVIOUS);
        rule("^(?:(?:перемотай|промотай|мотай|перемотка|skip|jump|go|fast)(?: it)? (?:вперед|forward)|вперед на|fast forward|forward)\\b(.*)$", (t, m) -> seek(CommandKind.FORWARD, m.group(1)));
        rule("^(?:(?:перемотай|промотай|отмотай|мотай|перемотка|skip|jump)(?: it)? (?:назад|back|backward)|назад на|rewind)\\b(.*)$", (t, m) -> seek(CommandKind.BACK, m.group(1)));
        rule("^(?:(?:ч?то|все) (?:это |сейчас |там |тут )*(?:играет|идет|звучит)(?: сейчас)?|что это за (?:песня|музыка|фильм|трек|видео|серия)|как называется (?:эта |этот |это )?(?:песня|музыка|фильм|трек|видео|серия)|"
                + "what s (?:playing|this song|on)(?: now)?|what is (?:playing|this song|this|on)(?: now)?|what (?:song|movie|film) is this)$", CommandKind.PLAYING);
        // the time of the way down, before "turn off"
        rule("^(?:отмени|выключи|отключи|сбрось|убери|останови|стоп|cancel|stop|turn off) (?:the )?(?:sleep )?(?:таймер|timer)(?: сна| выключения)?$", CommandKind.TIMER_OFF);
        rule("^(?:сколько (?:времени )?осталось(?: до выключения| до сна| на таймере)?|сколько на таймере|how (?:much|long)(?: time)? (?:is )?left(?: on the timer)?)$", CommandKind.TIMER_LEFT);
        rule("^(?:(?:(?:поставь|установи|включи|заведи|set|start) )?(?:a |the )?(?:sleep )?(?:таймер|timer)|(?:выключи(?:сь)?|отключи(?:сь)?|усни|засни|turn off|switch off|go to sleep|sleep)(?: проектор| телевизор| the projector| the tv)?"
                + "(?= (?:через|часа|часов|минут|in|after) ))\\b(.*)$", (t, m) -> timer(m.group(1)));
        rule("^(?:выключи (?:проект\\w*|устройство|телевизор)|выключись|выключайся|отключись|усни|засни|спать|иди спать|спокойной ночи|turn off the (?:projector|tv)|turn (?:yourself )?off|shut down|go to sleep|good night)$",
                CommandKind.SLEEP);
        // navigation
        rule("^(домой|на главную|наплавную|главная|главный экран|на главный экран|открой главный экран|home|go home|home screen)$", CommandKind.HOME);
        rule("^(?:(?:покажи|открой|show|open) )?(?:me )?(?:the )?(?:последн\\w*|недавн\\w*|открыт\\w*|запущенн\\w*|recent|running) (?:приложени[яе]|программ[ыу]|apps)$", FeatureId.SETTINGS_RECENTS);
        rule("^(?:(?:покажи|открой|включи|запусти|show|open|start) )?(?:the )?(?:трансляци\\w* экрана|повтор экрана|дублирование экрана|screen (?:casting|mirroring))$", FeatureId.SETTINGS_CASTING);
        rule("^(?:включи|запусти|покажи|start|show|turn on) (?:the )?(?:заставку|скринсейвер|screen ?saver)$", FeatureId.SETTINGS_SCREENSAVER_NOW);
        RULES.add(new Rule(OFF + "(?:заставку|скринсейвер|screen ?saver)$", SEC_SCREENSAVER));
        // inputs
        rule("^(?:(?:переключи(?:сь)?|включи|открой|покажи|поставь|перейди|давай|switch|switched|change|open|go|show)(?: input| source| проектор| телевизор| экран| the projector| the tv)?(?: на| в| to)? )?(?:the )?(?:на )?(?:вход |источник |input )?hdmi(?: номер| number)? ?(\\d)(?: вход| порт)?$",
                (t, m) -> new Cmd(CommandKind.INPUT, null, Integer.parseInt(m.group(1))));
        rule("^(?:переключи(?:сь)? на |включи |открой |switch to |open )?(?:the )?(?:(\\d) (?:вход|источник|hdmi)|(?:вход|input) (\\d)|(?:the )?(\\d) input)$",
                (t, m) -> new Cmd(CommandKind.INPUT, null, Integer.parseInt(m.group(1) != null ? m.group(1) : m.group(2) != null ? m.group(2) : m.group(3))));
        // projector
        rule("^(?:(?:" + DO + ") )?(?:the )?(?:автофокус(?:ировк[ау])?|autofocus|auto focus)" + PICTURE + "$|^наведи резкость" + PICTURE + "$|^сфокусируй(?:ся)?(?: изображение| картинку| экран)?$", CommandKind.AUTOFOCUS);
        rule("^(?:(?:включи|сделай|наведи|настрой|подстрой|поправь|исправь|проверь) )?фокус(?: экрана| изображения| картинки| проектора)?$|^(?:(?:fix|adjust|set) )?(?:the )?focus(?:ed)?(?: the (?:picture|image|screen|projector))?$", CommandKind.AUTOFOCUS);
        rule("^(?:(?:" + DO + ") )?(?:the )?(?:(?:авто ?)?трапеци[юя]|(?:авто ?)?коррекци[юя] трапеции|авто ?коррекци[юя]|(?:auto(?:matic)? )?keystone(?: correction)?)" + PICTURE + "$|"
                + "^(?:выровняй|выравнивай|выровни|вырвни|выравни|поправь|исправь) (?:картинку|изображение|экран)$|^straighten(?: up)? the (?:picture|image|screen)$", CommandKind.KEYSTONE);
        // modes: the sound first, its words are the longer ones
        mode(FeatureId.SOUND_MODE, "(?:звука?|sound)", "кино|фильма?|movie|cinema", "movie");
        mode(FeatureId.SOUND_MODE, "(?:звука?|sound)", "музык\\w*|music", "music");
        mode(FeatureId.SOUND_MODE, "(?:звука?|sound)", "спорта?|sports?", "sports");
        mode(FeatureId.SOUND_MODE, "(?:звука?|sound)", "караоке|karaoke", "karaoke");
        mode(FeatureId.SOUND_MODE, "(?:звука?|sound)", "стандарт\\w*|обычный|standard|normal", "standard");
        mode(FeatureId.SOUND_MODE, "", "музык\\w*|музыкальный|music", "music");
        mode(FeatureId.SOUND_MODE, "", "караоке|karaoke", "karaoke");
        rule("^(?:включи |поставь |turn on |start )?(?:the )?(?:игровой режим|режим игры?|game mode|gaming mode)$", FeatureId.GAME_MODE, "on");
        rule("^(?:выключи|отключи|turn off|stop) (?:the )?(?:игровой режим|режим игры?|game mode|gaming mode)$", FeatureId.GAME_MODE, "off");
        mode(FeatureId.PICTURE_MODE, "", "кино|фильма?|кинотеатр\\w*|movie|film|cinema", "movie", "cinema", "filmmaker");
        mode(FeatureId.PICTURE_MODE, "", "спорта?|спортивный|sports?", "sport");
        mode(FeatureId.PICTURE_MODE, "", "стандарт\\w*|обычный|standard|normal", "standard");
        mode(FeatureId.PICTURE_MODE, "", "ярк(?:ий|ого|ая)|динамич\\w*|bright|vivid|dynamic", "bright", "gorgeous", "performance");
        mode(FeatureId.PICTURE_MODE, "", "офис\\w*|презентаци\\w*|office|presentation", "office");
        mode(FeatureId.PICTURE_MODE, "", "ии|умный|автоматический|авто|ai|smart|auto", "ai");
        mode(FeatureId.PICTURE_MODE, "", "тв|телевизор\\w*|tv", "tv");
        mode(FeatureId.PICTURE_MODE, "", "мягкий|soft", "soft", "eye_care");
        mode(FeatureId.PICTURE_MODE, "", "imax|аймакс|ай макс", "imax");
        mode(FeatureId.PICTURE_MODE, "", "свой|мой|пользовательский|custom|my", "custom");
        rule("^(?:включи|turn on) (?:the )?(?:сглаживание(?: движения| движений)?|плавность|motion smoothing)$", FeatureId.PICTURE_MEMC, "medium", "low", "high");
        rule("^(?:выключи|отключи|убери|turn off) (?:the )?(?:сглаживание(?: движения| движений)?|плавность|motion smoothing)$", FeatureId.PICTURE_MEMC, "off");
        // places of the menu
        RULES.add(new Rule("(настройк\\w* звука|sound settings)", SEC_SOUND));
        RULES.add(new Rule("(настройк\\w* (изображения|картинки)|режим изображения|picture settings|picture mode)", SEC_PICTURE));
        RULES.add(new Rule("(яркост\\w*|brightness)", SEC_LAMP));
        RULES.add(new Rule("^(?:(?:включи|открой|подключи|покажи|настройки|turn on|open|connect) )?(?:блютуз?с?|блютус|bluetooth|наушники|headphones)$", SEC_BLUETOOTH));
        RULES.add(new Rule("^(?!(?:открой|open) ).*(источник\\w*|hdmi(?! ?\\d)|input source|inputs)", SEC_INPUT));
        // which one is meant is plain, what shall happen with it is not, or it is said in another language: the list of the inputs asks
        rule("^(?!(?:найди|найти|поищи|поиск|search|find) ).*hdmi ?\\d", (t, m) -> new Cmd(CommandKind.SECTION, SEC_INPUT, 0));
        rule("^(настройки|открой настройки|настройки проектора|settings|projector settings|open settings)$", CommandKind.SETTINGS);
        // questions
        rule(ANYWHERE + "(который час|сколько времени|сколько сейчас времени|what time|what s the time|current time)", CommandKind.TIME);
        rule("^(?:какое сегодня число|какой (?:сегодня|сейчас) день(?: недели)?|какая сегодня дата|what day is (?:it|today)(?: today)?|what s the date(?: today)?|what is the date(?: today)?|what s today s date)$", CommandKind.DATE);
        rule("^(?:какая )?(?:сейчас |сегодня |там )?погода(?: сейчас| сегодня| на улице)?$|^(?:сколько|какая температура) (?:сейчас )?(?:градусов )?на улице$|^(?:what s |what is )?(?:the )?weather(?: like)?(?: now| today)?$|^how is the weather$",
                CommandKind.WEATHER);
        rule("^(?:помощь|справка|что ты (?:умеешь|можешь)|какие есть команды|команды|help|what can you do|what can i say|commands)$", CommandKind.HELP);
        // YouTube search
        RULES.add(new Rule("^(?:(?:найди|найти|поищи|покажи|включи|поставь|search|find|play|show)(?: мне)? )?(.+?) (?:на|в|on|in) (?:ютубе|ютуб|youtube|you tube)$", CommandKind.YOUTUBE, 0));
        RULES.add(new Rule("^(?:(?:найди|поищи|открой|включи) )?(?:на |в )?(?:ютубе?|youtube|you tube)(?: найди| поищи| покажи| включи| search| play)? (.+)$", CommandKind.YOUTUBE, 0));
        // apps
        RULES.add(new Rule("^(?:открой|открыть|запусти|запустить|зайди в|перейди в|open|launch|start|go to) (.+)$", CommandKind.OPEN_APP, 0));
        RULES.add(new Rule("^(?:переключи(?:сь)? на|включи|включить|turn on|switch to) (.+)$", CommandKind.OPEN_APP, 1));                          // n=1: app or search
        RULES.add(new Rule("^(?:найди|найти|поищи|поиск|хочу посмотреть|хочу смотреть|давай посмотрим|посмотреть|search for|search|find|i want to watch|play the movie|play) (.+)$",
                CommandKind.SEARCH, 0));
        RULES.add(new Rule("^(?:покажи|show me) (.+)$", CommandKind.SEARCH, 1));                                                                  // n=1: perhaps something of the projector
    }

    /** Only a jump whose length is clear: "forward by a few minutes" is none, and neither is "back to the future". */
    private static Cmd seek(CommandKind way, String rest) {
        if (rest.isBlank()) return new Cmd(way, null, SOME_SECONDS);
        String time = rest.replaceFirst("^ (?:(?:на|by|for) )?", "");
        int s = time.matches("\\d+") ? Spoken.limited(time) : Spoken.seconds(time);
        return s == 0 ? null : new Cmd(way, null, s);
    }

    /** Whole minutes that are clear. Anything else opens the page of the timer: it never runs for another time than the one that was said. */
    private static Cmd timer(String rest) {
        Matcher bare = Pattern.compile("^(?: сна| выключения)?(?: на| for| to| через| in)? (\\d+)$", U).matcher(rest);
        if (bare.find()) {
            int minutes = Spoken.limited(bare.group(1));
            if (minutes >= BARE_MINUTES) return new Cmd(CommandKind.TIMER, null, minutes);
        }
        int s = Spoken.seconds(rest.replaceFirst("^(?: сна| выключения)?(?: (?:на|for|to|через|in|after))? ", ""));
        return s > 0 && s % 60 == 0 ? new Cmd(CommandKind.TIMER, null, s / 60) : Cmd.screen(FeatureId.SETTINGS_SLEEP_TIMER);
    }

    public static String normalize(String s) { return Spoken.normalize(s); }

    public static Cmd parse(String raw) { return parse(raw, name -> false); }

    /** {@code app}: whether there is an app of this name. It goes before a command that is only almost the same. */
    static Cmd parse(String raw, Predicate<String> app) {
        String t = Spoken.normalize(raw), plain = Spoken.plain(t);
        Cmd c = exact(t, plain);
        boolean name = c.n == 1 && (c.kind == CommandKind.OPEN_APP || c.kind == CommandKind.SEARCH);   // its verb fits an app, a film and the projector
        boolean loose = c.kind == CommandKind.UNKNOWN || c.kind == CommandKind.SECTION && (SEC_LAMP.equals(c.arg) || SEC_INPUT.equals(c.arg));   // only one word of it has a meaning
        Cmd near = name || loose ? NearMiss.of(plain, USUAL, name, s -> exact(s, s)) : null;
        return near == null || c.kind == CommandKind.OPEN_APP && app.test(c.arg) ? c : near;
    }

    private static Cmd exact(String t, String plain) {
        for (Rule r : RULES) {
            Matcher m = r.said.matcher(r.plain ? plain : t);
            Cmd c = m.find() ? r.cmd.apply(t, m) : null;
            if (c != null && meant(c, plain)) return c;
        }
        return new Cmd(CommandKind.UNKNOWN, null, 0);
    }

    /** "Not" in a sentence leaves only what is looked for, and "in an hour" only the timer and the pages of the menu. */
    private static boolean meant(Cmd c, String plain) {
        return switch (c.kind) {
            case OPEN_APP, SEARCH, YOUTUBE -> true;
            case TIMER, SCREEN, SECTION -> !NOT.matcher(plain).find();
            default -> !NOT.matcher(plain).find() && !LATER.matcher(plain).find();
        };
    }

    /** Whatever is said after one of these, it is no other command. "Turn up" and "volume down" are not among them: "the brightness" and "to 20" may follow. */
    private static final Pattern CLOSED = Pattern.compile("^(?:(?:с?делай )?(?:еще |чуть |немного |намного |гораздо )?(?:по)?(?:громче|тише)|(?:выключи|отключи) звук|без звука|"
            + "(?:make it )?(?:a bit |much )?(?:louder|quieter)|mute(?: the sound)?)$", U);

    /**
     * How long {@code said} has to stand as it is before it is done although the key is still held, below 0: it waits for the key and the
     * final text. A number, a time and most other sentences may go on: "turn off in one", "stop" and "home" are the beginning of something else too.
     */
    static long settled(String said) { return CLOSED.matcher(Spoken.normalize(said)).matches() ? SETTLED_MS : -1; }

    /** {@code said} is something that the projector can do, as far as it goes. */
    static boolean known(String said) {
        String t = Spoken.normalize(said);
        return switch (exact(t, Spoken.plain(t)).kind) {
            case OPEN_APP, SEARCH, YOUTUBE, UNKNOWN -> false;
            default -> true;
        };
    }

    /** What a number or a time may go on after: "twenty" in "twenty five" or in "twenty minutes", "an hour" in "an hour twenty". */
    private static final Pattern MORE_TO_COME = Pattern.compile("(?:\\d|\\b(?:час(?:а|ов)?|hours?|минуту|minute))$", U);

    /** {@code said} may be the beginning of another command: it ends in a number, "выключи проектор" may go on with "через час" and "стоп" with "таймер". */
    static boolean unfinished(String said) {
        String plain = Spoken.plain(Spoken.normalize(said));
        if (plain.matches(".* (?:на|до|to|by|for)")) return true;
        return switch (parse(said).kind) {
            case VOLUME_SET, LIGHT_SET, TIMER, FORWARD, BACK -> MORE_TO_COME.matcher(plain).find();
            case SLEEP -> true;
            case PAUSE, PLAY, NEXT, HOME -> List.of("останови", "стоп", "stop", "play", "вперед", "next", "home").contains(plain);
            default -> false;
        };
    }

    /** The commands that people say most, a # for any number: what was heard is held against them. None of them turns the projector off. */
    static final List<String> USUAL = List.of("сделай погромче", "сделай громче", "сделай потише", "сделай тише", "громкость #", "громкость # процентов", "поставь громкость на #",
            "поставь громкость на # процентов", "громкость на максимум", "громкость на минимум", "выключи звук", "включи звук", "пауза", "поставь на паузу", "продолжи", "следующая серия", "следующий трек", "следующее видео", "предыдущая серия",
            "предыдущий трек", "перемотай вперед", "перемотай назад", "перемотай вперед на # секунд", "перемотай назад на # секунд", "перемотай вперед на # минут", "перемотай назад на # минут",
            "что сейчас играет", "что это за песня", "что это за фильм", "на главную", "открой настройки", "покажи последние приложения", "трансляция экрана", "включи заставку", "переключи на hdmi #",
            "hdmi #", "вход #", "сделай автофокус", "автофокус", "выровняй картинку", "выровняй изображение", "исправь трапецию", "сделай ярче", "сделай темнее", "прибавь яркость", "убавь яркость",
            "яркость #", "яркость # процентов", "поставь яркость на #", "яркость на максимум", "яркость на минимум", "режим кино", "режим спорт", "включи режим кино", "включи режим спорт", "стандартный режим",
            "яркий режим", "режим музыка", "режим караоке", "включи игровой режим", "выключи игровой режим", "игровой режим", "включи защиту глаз", "выключи защиту глаз", "таймер сна", "таймер на # минут", "таймер сна на # минут",
            "таймер сна на # час", "выключи через # минут", "выключи через # час", "выключи через полчаса", "отмени таймер", "настройки звука", "настройки изображения", "включи блютуз", "который час",
            "какое сегодня число", "какая погода", "что ты умеешь",
            "make it louder", "turn it up", "turn it down", "set volume to # percent", "volume #", "set volume to maximum", "set volume to minimum", "mute the sound", "unmute", "pause", "resume", "next episode", "next video", "next track", "previous episode",
            "previous track", "fast forward", "rewind", "skip forward # seconds", "rewind # seconds", "skip forward # minutes", "what is playing", "go home", "open settings", "show recent apps",
            "screen casting", "start the screensaver", "switch to hdmi #", "focus the picture", "autofocus", "straighten the picture", "make it brighter", "make it darker", "turn the brightness up",
            "turn the brightness down", "brightness #", "set brightness to # percent", "set brightness to maximum", "set brightness to minimum", "movie mode", "sport mode", "standard mode", "turn on game mode", "turn off game mode",
            "turn on eye protection", "sleep timer # minutes", "sleep timer # hour", "turn off in # minutes", "turn off in # hour", "cancel the timer", "sound settings", "picture settings", "open bluetooth",
            "what time is it", "what day is it", "what is the weather", "what can you do");

    /** What the capsule offers somebody who holds the key and says nothing, by the language of the speech; none for a language without commands. */
    static List<String> examples(String language) {
        return switch (language) {
            case "ru" -> List.of("Сделай погромче", "Режим кино", "Переключи на HDMI 1", "Выключи через 30 минут", "Перемотай вперёд на минуту", "Который час", "Сделай ярче", "Какая погода");
            case "en" -> List.of("Make it louder", "Movie mode", "Switch to HDMI 1", "Turn off in 30 minutes", "Skip forward one minute", "What time is it", "Make it brighter", "What is the weather");
            default -> List.of();
        };
    }

    /**
     * Words that somebody says to a projector more often than others: the usual commands, how a search begins, the apps by their spoken
     * names. A recogniser that takes such hints (RecognizerIntent.EXTRA_BIASING_STRINGS) hears them better.
     */
    static List<String> hints() {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (String u : USUAL) out.add(u.replace("hdmi", "аш ди эм ай").replaceAll(" ?#.*", ""));
        out.addAll(List.of("открой", "запусти", "найди", "включи", "на ютубе", "хочу посмотреть", "процентов", "минут", "h d m i", "open", "find", "play", "on youtube", "i want to watch", "percent", "minutes"));
        out.addAll(AppMatcher.names());
        return new ArrayList<>(out);
    }
}
