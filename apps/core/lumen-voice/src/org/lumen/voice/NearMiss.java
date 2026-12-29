// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.voice;

import java.util.List;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A sentence that is almost a command: a recogniser drops the first sound, hears another ending or joins two words ("делай громче",
 * "выровни картинку", "наплавную"). It counts as the usual command that it is closest to when few letters are different and no other
 * command is as close. Its numbers have to be there: they are never guessed. Plain Java.
 */
final class NearMiss {
    private static final Pattern NUMBER = Pattern.compile("\\d+");

    private NearMiss() {}

    /** The command that {@code said} was meant to be, null for none. {@code usual}: whole sentences, # for a number; {@code parse} reads one of them. */
    static Commands.Cmd of(String said, List<String> usual, Function<String, Commands.Cmd> parse) {
        Matcher m = NUMBER.matcher(said);
        String number = m.find() ? m.group() : null;
        if (number != null && m.find()) return null;                  // two numbers: nobody knows which one is meant
        String letters = letters(number == null ? said : said.replace(number, "#"));
        int allowed = allowed(letters.length());
        if (allowed == 0) return null;
        Commands.Cmd best = null;
        int least = allowed + 1;
        boolean tied = false;
        for (String u : usual) {
            if ((number != null) != u.contains("#")) continue;
            int d = AppMatcher.distance(letters, letters(u));
            if (d > allowed || d > least) continue;
            Commands.Cmd c = parse.apply(number == null ? u : u.replace("#", number));
            if (d < least) {
                best = c;
                least = d;
                tied = false;
            } else if (!same(best, c)) {
                tied = true;
            }
        }
        return tied ? null : best;
    }

    private static boolean same(Commands.Cmd a, Commands.Cmd b) { return a.toString().equals(b.toString()); }

    /** The words without their gaps: where one ends is what is misheard most. */
    private static String letters(String s) { return s.replace(" ", ""); }

    /** So many letters may be different. A short word has none: "пауза" and "фаза" are two words. */
    private static int allowed(int length) { return length < 5 ? 0 : length < 9 ? 1 : length < 12 ? 2 : length < 20 ? 3 : length / 5; }
}
