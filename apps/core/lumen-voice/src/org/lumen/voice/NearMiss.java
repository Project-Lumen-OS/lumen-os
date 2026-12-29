// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.voice;

import java.util.List;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A sentence in which one word was misheard: "выровни картинку", "выключи зук". It counts as the usual command that has all its other words,
 * when that word sounds like the one in its place and is none that says something of its own ({@link #own}), and when no other command
 * fits as well. A word more or less is another sentence. Its numbers have to be there: they are never guessed. Plain Java.
 */
final class NearMiss {
    private static final Pattern NUMBER = Pattern.compile("\\d+");

    /**
     * Words with a meaning of their own, by their beginnings: whoever says one of them means it. The words of the usual commands belong to them
     * too. Short words are not here: none of them is ever taken for another one.
     */
    private static final Pattern OWN = Pattern.compile("(?:"
            // on, off, more, less, no
            + "включ|выключ|отключ|подключ|переключ|ключ|убер|убир|сним|сброс|отмен|отмот|останов|прекрат|перестан|хватит|нельзя|никогда|закр|запус|верн|прибав|убав|добав|увелич|уменьш|подним|сниз|пониз|повыс|больш|меньш|"
            + "вверх|вниз|выше|ниже|громк|громч|погромч|тише|потиш|тихо|ярк|ярч|поярч|темн|потемн|тускл|светл|полн|enable|disable|play|start|stop|cancel|close|raise|lower|increas|decreas|reduc|less|more|high|down|never|"
            + "loud|quiet|soft|light|dark|dim|bright|remind|напомн|"
            // what a command is about
            + "звук|свет|резк|четк|контраст|цвет|оттен|насыщ|температур|скорост|масштаб|застав|скринсейвер|экран|режим|таймер|проект|телевиз|вход|выход|источник|фокус|трапец|субтитр|язык|канал|ярост|фильм|сериал|"
            + "volume|sound|sharp|contrast|colou?r|speed|screen|mode|timer|input|output|source|focus|keystone|subtitle|language|channel|movie|film|series|projector|"
            // times
            + "час|минут|секунд|недел|завтра|hour|minute|second|week|tomorrow)\\w*", Spoken.U);

    private NearMiss() {}

    /**
     * The command that {@code said} was meant to be, null for none. {@code usual}: whole sentences, # for a number; {@code parse} reads one of
     * them. {@code name}: the words may be the name of a film or an app ("включи звонок"), so only the end of a word may be different.
     */
    static Commands.Cmd of(String said, List<String> usual, boolean name, Function<String, Commands.Cmd> parse) {
        Matcher m = NUMBER.matcher(said);
        String number = m.find() ? m.group() : null;
        if (number != null && m.find()) return null;                  // two numbers: nobody knows which one is meant
        String[] heard = (number == null ? said : said.replace(number, "#")).split(" ");
        Commands.Cmd found = null;
        for (String u : usual) {
            int at = misheard(heard, u.split(" "));
            if (at < 0 || own(heard[at], usual) || !(name ? sameButEnd(heard[at], u.split(" ")[at]) : close(heard[at], u.split(" ")[at]))) continue;
            Commands.Cmd c = parse.apply(number == null ? u : u.replace("#", number));
            if (found != null && !found.toString().equals(c.toString())) return null;   // "ыключи звук": on or off?
            found = c;
        }
        return found;
    }

    /** The place of the only word of {@code said} that is another one in {@code usual}, below 0 when there is no such place. A longer word next to it has to be the same: "ярость 2" is no brightness. */
    private static int misheard(String[] said, String[] usual) {
        if (said.length != usual.length) return -1;
        int at = -1;
        boolean sure = false;
        for (int i = 0; i < said.length; i++) {
            if (said[i].equals(usual[i])) sure |= said[i].length() > 3;
            else if (at < 0) at = i;
            else return -1;
        }
        return sure ? at : -1;
    }

    /** {@code word} says something of its own, so it is never another word that was misheard. */
    static boolean own(String word, List<String> usual) {
        if (OWN.matcher(word).matches()) return true;
        for (String u : usual) if (List.of(u.split(" ")).contains(word)) return true;
        return false;
    }

    /** One letter is another one, of a long word with the same first letter two, of four letters one is lost; or the word only ends in another way, "открыли" for "открой". */
    private static boolean close(String heard, String usual) {
        int longer = Math.max(heard.length(), usual.length()), d = AppMatcher.distance(heard, usual);
        if (longer < 5) return longer == 4 && d == 1 && heard.length() == 3;
        return d <= (longer < 7 || heard.charAt(0) != usual.charAt(0) ? 1 : 2) || d <= 3 && heard.regionMatches(0, usual, 0, 4);
    }

    /** Only the last two letters of a longer word are others. */
    private static boolean sameButEnd(String heard, String usual) {
        int n = heard.length();
        return n > 4 && n == usual.length() && heard.regionMatches(0, usual, 0, n - 2);
    }
}
