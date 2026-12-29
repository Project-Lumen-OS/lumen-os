// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.voice;

import java.util.List;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A sentence that is almost a command: a recogniser drops the first sound, hears another ending or joins two words ("делай громче",
 * "выровни картинку", "наплавную"). It counts as the usual command that it is closest to when few letters are different, in no word too many,
 * and no other command is nearly as close. Its numbers have to be there: they are never guessed. Plain Java.
 */
final class NearMiss {
    private static final Pattern NUMBER = Pattern.compile("\\d+");

    private NearMiss() {}

    /**
     * The command that {@code said} was meant to be, null for none. {@code usual}: whole sentences, # for a number; {@code parse} reads one of
     * them. {@code name}: the words may be the name of a film or an app ("включи звонок"), so only the ends of words may be different.
     */
    static Commands.Cmd of(String said, List<String> usual, boolean name, Function<String, Commands.Cmd> parse) {
        Matcher m = NUMBER.matcher(said);
        String number = m.find() ? m.group() : null;
        if (number != null && m.find()) return null;                  // two numbers: nobody knows which one is meant
        String heard = number == null ? said : said.replace(number, "#"), letters = letters(heard);
        int least = allowed(letters.length()) + 1;
        String best = null;
        for (String u : usual) {
            if ((number != null) != u.contains("#") || !(name ? sameButEnds(heard, u) : sameWords(heard, u))) continue;
            int d = AppMatcher.distance(letters, letters(u));
            if (d >= least) continue;
            best = u;
            least = d;
        }
        if (best == null) return null;
        Function<String, Commands.Cmd> read = u -> parse.apply(number == null ? u : u.replace("#", number));
        Commands.Cmd c = read.apply(best);
        for (String u : usual) {
            if ((number != null) == u.contains("#") && AppMatcher.distance(letters, letters(u)) <= least + 1 && !told(heard, best, u) && !read.apply(u).toString().equals(c.toString())) return null;
        }
        return c;
    }

    /** The words without their gaps: where one ends is what is misheard most. */
    private static String letters(String s) { return s.replace(" ", ""); }

    /** So many letters may be different. A short word has none: "пауза" and "фаза" are two words. */
    private static int allowed(int length) { return length < 5 ? 0 : length < 9 ? 1 : length < 12 ? 2 : length < 20 ? 3 : length / 5; }

    /** No word is another one: "какая природа" is not "какая погода", and of a short one a letter may be lost at most. Where words were joined or cut in two nobody can tell. */
    private static boolean sameWords(String said, String usual) {
        String[] a = said.split(" "), b = usual.split(" ");
        if (a.length != b.length) return true;
        for (int i = 0; i < a.length; i++) {
            int length = Math.max(a[i].length(), b[i].length()), lost = Math.abs(a[i].length() - b[i].length());
            boolean ending = a[i].regionMatches(0, b[i], 0, 4);   // "открыли" for "открой"
            if (length > 3 && !ending && AppMatcher.distance(a[i], b[i]) > (length < 5 ? Math.min(lost, 1) : length < 7 ? 1 : length * 3 / 8)) return false;
        }
        return true;
    }

    /** One word was heard exactly that is in {@code best} and not in {@code other}. "Ключи звук" has none: on or off? */
    private static boolean told(String said, String best, String other) {
        String[] a = said.split(" "), b = best.split(" "), c = other.split(" ");
        if (a.length != b.length || a.length != c.length) return false;
        for (int i = 0; i < a.length; i++) if (a[i].equals(b[i]) && !a[i].equals(c[i])) return true;
        return false;
    }

    /** The same words, and of a long one the last two letters may be others: "последнее приложение" for "последние приложения". */
    private static boolean sameButEnds(String said, String usual) {
        String[] a = said.split(" "), b = usual.split(" ");
        if (a.length != b.length) return false;
        for (int i = 0; i < a.length; i++) {
            int n = a[i].length();
            if (!a[i].equals(b[i]) && (n < 5 || n != b[i].length() || !a[i].regionMatches(0, b[i], 0, n - 2))) return false;
        }
        return true;
    }
}
