// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.voice;

import java.util.HashMap;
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
    /** "выключить звук" is "выключи звук". */
    private static final Pattern TO_SWITCH = Pattern.compile("\\b(\\w*ключ)ить\\b", U);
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

    /** Lower case, ё as е, no punctuation, single spaces, without a leading wake word or "please". */
    static String normalize(String s) {
        if (s == null) return "";
        String t = s.toLowerCase(Locale.ROOT).replace('ё', 'е');
        t = t.replaceAll("[^\\p{L}\\p{N}%+ ]", " ").replaceAll("\\s+", " ").trim();
        t = t.replaceAll("^(окей |ок |эй |hey |ok )?(люмен|lumen|ассистент|assistant)\\b ?", "");
        return Pattern.compile("\\b(пожалуйста|please)\\b", U).matcher(t).replaceAll("").replaceAll("\\s+", " ").trim();
    }

    /** {@code t} (normalised) with digits for its numbers and HDMI in one word. Only for commands: the name of a film keeps its words. */
    static String plain(String t) {
        String s = HDMI.matcher(TO_SWITCH.matcher(t).replaceAll("$1и")).replaceAll("hdmi").replaceAll("hdmi(\\d)", "hdmi $1").replace("per cent", "percent").replace("one hundred", "hundred");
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

    private static final Pattern HOURS = Pattern.compile("(?:(\\d+) )?(?:час(?:а|ов)?|hours?)\\b", U), MINUTES = Pattern.compile("(?:(\\d+) )?(?:минут\\w*|мин|minutes?)\\b", U),
            HALF = Pattern.compile("\\b(?:полчаса|пол часа|half an hour|half hour)\\b", U), ONE_AND_HALF = Pattern.compile("\\b(?:полтора часа|1 and a half hours?|hour and a half)\\b", U),
            SECONDS = Pattern.compile("(?:(\\d+) )?(?:секунд\\w*|сек|seconds?)\\b", U);

    /** The time in {@code t} ({@link #plain}) in seconds, 0 for none: "1 час 20 минут", "полчаса", "10 секунд". */
    static int seconds(String t) {
        if (ONE_AND_HALF.matcher(t).find()) return 90 * 60;
        if (HALF.matcher(t).find()) return 30 * 60;
        return 3600 * count(HOURS, t) + 60 * count(MINUTES, t) + count(SECONDS, t);
    }

    private static int count(Pattern unit, String t) {
        Matcher m = unit.matcher(t);
        return !m.find() ? 0 : m.group(1) == null ? 1 : limited(m.group(1));
    }

    /** A number of a sentence, never too large for what is counted with it. */
    static int limited(String digits) { return digits.length() > 4 ? 9999 : Integer.parseInt(digits); }
}
