// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.voice;

import java.util.List;
import java.util.Locale;
import java.util.function.BiFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The voice assistant: the commands the projector understands by itself, offline and at once,
 * in Russian and English. Pure Java (no Android calls). Anything else goes to Lumen Home search.
 */
public final class Commands {
    /** One parsed command. {@code arg}: app name, search text or quick panel section; {@code n}: steps or percent. */
    public static final class Cmd {
        public final CommandKind kind;
        public final String arg;
        public final int n;

        Cmd(CommandKind kind, String arg, int n) {
            this.kind = kind;
            this.arg = arg;
            this.n = n;
        }

        @Override public String toString() {
            return kind + (arg != null ? "(" + arg + ")" : "") + (n != 0 ? "[" + n + "]" : "");
        }
    }

    /** The places of the menu that the commands open (lumen-menu MenuSpec, "input": the Source key). */
    public static final String SEC_SOUND = "sound", SEC_PICTURE = "picture", SEC_LAMP = "lamp",
            SEC_INPUT = "input";

    /**
     * Cyrillic counts as letters for \\b and \\w: on Android (ICU) that is the default and the flag is refused
     * ("UNICODE_CHARACTER_CLASS flag not supported", a crash); the JVM tests need it.
     */
    private static final int U = unicodeFlag();

    private static int unicodeFlag() {
        try {
            Pattern.compile("a", Pattern.UNICODE_CHARACTER_CLASS);
            return Pattern.UNICODE_CHARACTER_CLASS;
        } catch (IllegalArgumentException e) {
            return 0;
        }
    }

    private Commands() {}

    /** Lower case, ё -> е, no punctuation, single spaces, without a leading wake word or "please". */
    public static String normalize(String s) {
        if (s == null) return "";
        String t = s.toLowerCase(Locale.ROOT).replace('ё', 'е');
        t = t.replaceAll("[^\\p{L}\\p{N}%+ ]", " ").replaceAll("\\s+", " ").trim();
        t = t.replaceAll("^(окей |ок |эй |hey |ok )?(люмен|lumen|ассистент|assistant)\\b ?", "");
        t = t.replaceAll("\\b(пожалуйста|please)\\b", "").replaceAll("\\s+", " ").trim();
        return t;
    }

    /** What may be said, and the command that it is ({@code cmd} gets the normalised words and the match). */
    private record Rule(Pattern said, BiFunction<String, Matcher, Cmd> cmd) {
        Rule(String said, BiFunction<String, Matcher, Cmd> cmd) { this(Pattern.compile(said, U), cmd); }

        Rule(String said, CommandKind kind) { this(said, (t, m) -> new Cmd(kind, null, 0)); }

        /** A place of the menu. */
        Rule(String said, String section) { this(said, (t, m) -> new Cmd(CommandKind.SECTION, section, 0)); }

        /** The rest of the words is what the command is about. */
        static Rule rest(String said, CommandKind kind, int n) { return new Rule(said, (t, m) -> new Cmd(kind, m.group(1).trim(), n)); }
    }

    private static final Pattern MUCH = Pattern.compile("(намного|гораздо|сильно|much|a lot)", U);

    private static int steps(String t) { return MUCH.matcher(t).find() ? 5 : 2; }

    /** The first one that fits is the command. */
    private static final List<Rule> RULES = List.of(
            // volume
            new Rule("^(?:сделай |поставь |установи |set )?(?:громкость|звук|volume)(?: на| в| to| at)? (\\d{1,3}) ?(?:%|процент\\w*|percent)?$",
                    (t, m) -> new Cmd(CommandKind.VOLUME_SET, null, Math.min(100, Integer.parseInt(m.group(1))))),
            new Rule("\\b(без звука|выключи звук|отключи звук|заглуши|mute|silence)\\b", CommandKind.MUTE),
            new Rule("^(включи звук|верни звук|unmute|sound on)$", CommandKind.UNMUTE),
            new Rule("(погромче|громче|louder|volume up|turn it up|turn up)", (t, m) -> new Cmd(CommandKind.VOLUME_UP, null, steps(t))),
            new Rule("(потише|тише|quieter|volume down|turn it down|turn down)", (t, m) -> new Cmd(CommandKind.VOLUME_DOWN, null, steps(t))),
            // media
            new Rule("^(пауза|поставь на паузу|на паузу|останови|стоп|pause|stop)$", CommandKind.PAUSE),
            new Rule("^(продолжи|продолжить|играй|воспроизведи|сними с паузы|play|resume|continue)$", CommandKind.PLAY),
            new Rule("^(следующ\\w*|дальше|вперед|next)( серия| трек| видео| episode| track| video)?$", CommandKind.NEXT),
            new Rule("^(предыдущ\\w*|назад к предыдущ\\w*|previous)( серия| трек| видео| episode| track| video)?$", CommandKind.PREVIOUS),
            // navigation
            new Rule("^(домой|на главную|главная|главный экран|на главный экран|home|go home|home screen)$", CommandKind.HOME),
            // projector
            new Rule("(автофокус|сфокусируй|наведи резкость|фокус|focus)", CommandKind.AUTOFOCUS),
            new Rule("(трапеци|выровняй (картинку|изображение|экран)|keystone|straighten)", CommandKind.KEYSTONE),
            new Rule("(настройк\\w* звука|sound settings)", SEC_SOUND),
            new Rule("(настройк\\w* (изображения|картинки)|режим изображения|picture settings|picture mode)", SEC_PICTURE),
            new Rule("(яркост\\w*|brightness)", SEC_LAMP),
            new Rule("^(?!(?:открой|open) ).*(источник\\w*|hdmi|input source|inputs)", SEC_INPUT),
            new Rule("^(настройки|открой настройки|настройки проектора|settings|projector settings|open settings)$", CommandKind.SETTINGS),
            // time
            new Rule("(который час|сколько времени|сколько сейчас времени|what time|what s the time|current time)", CommandKind.TIME),
            // YouTube search
            Rule.rest("^(?:(?:найди|найти|поищи|покажи|включи|поставь|search|find|play|show)(?: мне)? )?(.+?) (?:на|в|on|in) (?:ютубе|ютуб|youtube|you tube)$",
                    CommandKind.YOUTUBE, 0),
            Rule.rest("^(?:(?:найди|поищи|открой|включи) )?(?:на |в )?(?:ютубе?|youtube|you tube)(?: найди| поищи| покажи| включи| search| play)? (.+)$",
                    CommandKind.YOUTUBE, 0),
            // apps
            Rule.rest("^(?:открой|открыть|запусти|запустить|зайди в|перейди в|open|launch|start|go to) (.+)$", CommandKind.OPEN_APP, 0),
            Rule.rest("^(?:включи|включить|turn on) (.+)$", CommandKind.OPEN_APP, 1),                          // n=1: app or search
            Rule.rest("^(?:найди|найти|поищи|поиск|покажи|хочу посмотреть|хочу смотреть|давай посмотрим|посмотреть|search for|search|find|show me|i want to watch|play the movie|play) (.+)$",
                    CommandKind.SEARCH, 0));

    public static Cmd parse(String raw) {
        String t = normalize(raw);
        for (Rule r : RULES) {
            Matcher m = r.said.matcher(t);
            if (m.find()) return r.cmd.apply(t, m);
        }
        return new Cmd(CommandKind.UNKNOWN, null, 0);
    }
}
