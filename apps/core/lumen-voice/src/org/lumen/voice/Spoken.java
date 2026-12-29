// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.voice;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Words as a recogniser writes them, brought to one form for the commands: lower case, no punctuation, numbers as digits, HDMI in one
 * word. One recogniser writes "HDMI 2" and "30%", another one "аш ди эм ай два" and "тридцать процентов". Plain Java.
 */
final class Spoken {
    /**
     * Cyrillic counts as letters for \\b and \\w: on Android (ICU) that is the default and the flag is refused
     * ("UNICODE_CHARACTER_CLASS flag not supported", a crash); the JVM tests need it.
     */
    static final int U = unicodeFlag();

    private static final Map<String, Integer> NUMBERS = new HashMap<>();
    /** HDMI letter by letter, also as it is misheard. */
    private static final Pattern HDMI = Pattern.compile("\\b(?:(?:аш|наш|эйч|эш|аж|аз|hd|h) ?(?:ди|дие|дию|дии|диэ|диэм|d) ?(?:эм|эмм|м|am|m)? ?(?:ай|эй|май|мэй|эмай|эммай|и|i)|(?:hd|h) ?(?:am|m) i)\\b", U);
    /** "выключить звук", "выключай звук" and "выключите звук" are "выключи звук". */
    private static final Pattern TO_SWITCH = Pattern.compile("\\b(\\w*ключ)(?:ить|ите|ай|айте)\\b", U);
    /** A time, and not the number 2: "rewind one second". */
    private static final Pattern ONE_SECOND = Pattern.compile("\\b(?:one|an?) second\\b", U);
    private static final Pattern HEARD_TWO = Pattern.compile("\\bhdmi (?:to|too)\\b", U);

    private static int unicodeFlag() {
        try {
            Pattern.compile("a", Pattern.UNICODE_CHARACTER_CLASS);
            return Pattern.UNICODE_CHARACTER_CLASS;
        } catch (IllegalArgumentException e) {
            return 0;
        }
    }

    private static void number(int n, String... words) { for (String w : words) NUMBERS.put(w, n); }

    static {
        number(0, "ноль", "нуль", "ноля", "zero");
        number(1, "один", "одна", "одну", "одного", "первый", "первую", "one", "first");
        number(2, "два", "две", "двух", "второй", "вторую", "two", "second");
        number(3, "три", "трех", "третий", "третью", "three", "third");
        number(4, "четыре", "четырех", "четвертый", "four", "fourth");
        number(5, "пять", "пяти", "five");
        number(6, "шесть", "шести", "six");
        number(7, "семь", "семи", "seven");
        number(8, "восемь", "восьми", "eight");
        number(9, "девять", "девяти", "nine");
        String[] teens = {"десять", "одиннадцать", "двенадцать", "тринадцать", "четырнадцать", "пятнадцать", "шестнадцать", "семнадцать", "восемнадцать", "девятнадцать"},
                ten = {"ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen"};
        for (int i = 0; i < 10; i++) number(10 + i, teens[i], teens[i].substring(0, teens[i].length() - 1) + "и", ten[i]);
        number(20, "двадцать", "двадцати", "twenty");
        number(30, "тридцать", "тридцати", "thirty");
        number(40, "сорок", "сорока", "forty");
        number(50, "пятьдесят", "пятидесяти", "fifty");
        number(60, "шестьдесят", "шестидесяти", "sixty");
        number(70, "семьдесят", "семидесяти", "seventy");
        number(80, "восемьдесят", "восьмидесяти", "eighty");
        number(90, "девяносто", "девяноста", "ninety");
        number(100, "сто", "ста", "hundred");
    }

    private Spoken() {}

    /** Lower case, ё as е, no punctuation but the point of "2.5", single spaces, without a leading wake word or "please". */
    static String normalize(String s) {
        if (s == null) return "";
        String t = s.toLowerCase(Locale.ROOT).replace('ё', 'е');
        t = t.replaceAll("(?<=\\d)[.,](?=\\d)", ".").replaceAll("(?!(?<=\\d)\\.\\d)[^\\p{L}\\p{N}%+ ]", " ").replaceAll("\\s+", " ").trim();
        t = t.replaceAll("^(окей |ок |эй |hey |ok )?(люмен|lumen|ассистент|assistant)\\b ?", "");
        return Pattern.compile("\\b(пожалуйста|please)\\b", U).matcher(t).replaceAll("").replaceAll("\\s+", " ").trim();
    }

    /** {@code t} (normalised) with digits for its numbers and HDMI in one word. Only for commands: the name of a film keeps its words. */
    static String plain(String t) {
        String s = HDMI.matcher(ONE_SECOND.matcher(TO_SWITCH.matcher(t).replaceAll("$1и")).replaceAll("1 seconds")).replaceAll("hdmi").replaceAll("hdmi(\\d)", "hdmi $1").replace("per cent", "percent").replace("one hundred", "hundred");
        return HEARD_TWO.matcher(digits(s)).replaceAll("hdmi 2");
    }

    private static String digits(String t) {
        StringBuilder out = new StringBuilder();
        Integer sum = null;                                           // the number so far
        int room = 0;                                                 // what is below it can still be a part of it: ten after "twenty", a hundred after "hundred"
        for (String w : t.split(" ")) {
            Integer n = NUMBERS.get(w);
            if (n != null && sum != null && n > 0 && n < room) {
                sum += n;
            } else {
                if (sum != null) add(out, sum.toString());
                sum = n;
                if (n == null) add(out, w);
            }
            room = n == null || n < 20 ? 0 : n < 100 ? 10 : 100;
        }
        if (sum != null) add(out, sum.toString());
        return out.toString();
    }

    private static void add(StringBuilder b, String w) {
        if (b.length() > 0) b.append(' ');
        b.append(w);
    }

    private static final String N = "(\\d+(?:\\.\\d+)?)", AND = "(?:(?:и|and) )?", HOURS = "(?:час(?:а|ов|ик)?|hours?)", MINUTES = "(?:минут(?:а|у|ы|ку)?|мин|minutes?)", SECONDS = "(?:секунд(?:а|у|ы|очку)?|сек|seconds?)";

    /** How a time is said without "number, unit", and what it means. */
    private record Way(Pattern said, String means) {
        Way(String said, String means) { this(Pattern.compile(said, U), means); }
    }

    /** One after the other: each takes what the ones before it have made of the words. */
    private static final List<Way> WAYS = List.of(
            new Way("\\bполтор[аы]\\b", "1.5"),
            new Way("\\b(\\d+) (?:с половиной|and (?:a )?half)\\b", "$1.5"),
            new Way("^(?:пол ?часа|(?:a )?half (?:an )?hour)$", "30 минут"),
            new Way("^(?:пол ?минуты|half a minute)$", "30 секунд"),
            new Way("(?<!\\d )\\b(?:an? )?(час|часик|hour|минуту|минутку|minute|секунду|секундочку)\\b", "1 $1"),
            new Way("\\b(\\d+) (" + HOURS + "|" + MINUTES + ") (?:с половиной|and (?:a )?half)\\b", "$1.5 $2"),
            new Way("^(часа|часов|минут|секунд) (?:на |через )?" + N + "$", "$2 $1"));                          // "минут на 20"
    /** Hours, minutes, seconds, and a last number without its unit: "1 час 20". */
    private static final Pattern TIME = Pattern.compile("(?:" + N + " " + HOURS + " )?(?:" + AND + N + " " + MINUTES + " )?(?:" + AND + N + " " + SECONDS + " )?(?:" + AND + "(\\d\\d?) )?", U);

    /** {@code t} ({@link #plain}) in seconds when all of it is a time, else 0: "1 час 20 минут", "полчаса", "минут 10", but not "несколько минут". */
    static int seconds(String t) {
        String s = t;
        for (Way w : WAYS) s = w.said.matcher(s).replaceAll(w.means);
        Matcher m = TIME.matcher(s + " ");
        if (!m.matches()) return 0;
        double sum = 3600 * count(m.group(1)) + 60 * count(m.group(2)) + count(m.group(3));
        if (m.group(4) == null) return (int) Math.round(sum);
        int last = limited(m.group(4)), unit = m.group(3) != null ? 0 : m.group(2) != null ? 1 : m.group(1) != null ? 60 : 0;
        return unit == 0 || last < 5 || last > 59 ? 0 : (int) Math.round(sum) + unit * last;                      // "час два" is one hour or two
    }

    private static double count(String number) { return number == null ? 0 : Math.min(9999, Double.parseDouble(number)); }

    /** A number of a sentence, never too large for what is counted with it. */
    static int limited(String digits) { return digits.length() > 4 ? 9999 : Integer.parseInt(digits); }
}
