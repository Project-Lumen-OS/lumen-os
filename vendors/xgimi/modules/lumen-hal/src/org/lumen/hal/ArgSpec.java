// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hal;

import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * lumen-hal: the argument range of one allow-listed call, checked by {@link AidlTransport} on the written argument words
 * before anything is sent (plain Java, host-tested). The HIDL transport asks it too. The text is
 * the column values of the list of calls of the app (calls.tsv beside its sources), which the class with its calls is made of.
 *
 * Grammar: spec = alt (";" alt)*; alt = "-" (no argument word) | word ("," word)*; word = INT | INT ".." INT |
 * INT ("|" INT)+ (one of these values) | "f:" FLOAT | "f:" FLOAT ".." FLOAT (one float word, read back as a float that must be within the range; -0.0 only
 * where the lower bound is below zero) | "d:" FLOAT
 * ".." FLOAT (one Parcel.writeDouble: two words, the low half first as the parcel stores it, read back as a double
 * that must be finite and within the range; the bounds may be negative) | "s:" INT
 * (one Parcel.writeString of at most INT chars, never null) | "b" N ":" INT ".." INT (N = 1..4: the word's N low bytes,
 * little endian as Parcel packs a byte[], each within the range 0..255, the bytes above them zero). One word per Parcel
 * int32 slot: writeInt, writeBoolean (0 / 1) and writeByte (sign-extended) each fill one, writeFloat one, writeDouble
 * two; a string fills
 * its length word, then its UTF-16 chars and the closing zero padded to whole words; writeByteArray fills its length
 * word and one word per four bytes (the last one zero padded), so a 7-byte array of 0..100 is "7,b4:0..100,b3:0..100".
 * Example: "5,10;11,10" = (5, 10) or (11, 10); "1..5,f:0" = an int 1..5 followed by the float 0.0; "5..6,f:0.5..45" =
 * 5 or 6, then a float from 0.5 to 45; "1..99,s:512" = an int 1..99, then a string of at most 512 chars; "80|90|100" =
 * one of three values; "d:-0.02..0.02" = one double from -0.02 to 0.02.
 */
public final class ArgSpec {
    /** What one word of a spec allows: how many of the argument words it takes from {@code at} on, 0 when they are none of it. */
    private interface Word { int takes(int[] words, int at); }

    /** The specs that this process has met, by their text: they are asked before every call. A malformed one has no alternative, so it matches nothing. */
    private static final Map<String, Word[][]> READ = new ConcurrentHashMap<>();

    private ArgSpec() {}

    /** True when the words are one of the alternatives of a well-formed spec (a malformed spec matches nothing). */
    public static boolean matches(String spec, int[] words) {
        if (spec == null || words == null) return false;
        for (Word[] alternative : READ.computeIfAbsent(spec, ArgSpec::read)) if (matches(alternative, words)) return true;
        return false;
    }

    /** Every word of the spec takes its own, and none may be left over. */
    private static boolean matches(Word[] alternative, int[] words) {
        int at = 0;
        for (Word w : alternative) {
            int n = at < words.length ? w.takes(words, at) : 0;
            if (n == 0) return false;
            at += n;
        }
        return at == words.length;
    }

    /** null when spec is well formed, else why not. */
    public static String error(String spec) {
        if (spec == null || spec.isEmpty()) return "empty argument spec";
        for (String alternative : spec.split(";", -1)) {
            if (alternative.equals("-")) continue;
            for (String w : alternative.split(",", -1)) if (word(w) == null) return "bad word '" + w + "' in " + spec;
        }
        return null;
    }

    private static Word[][] read(String spec) {
        if (error(spec) != null) return new Word[0][];
        return Arrays.stream(spec.split(";", -1))
                .map(a -> a.equals("-") ? new Word[0] : Arrays.stream(a.split(",", -1)).map(ArgSpec::word).toArray(Word[]::new)).toArray(Word[][]::new);
    }

    /** Null when it is malformed. */
    private static Word word(String w) {
        try {
            if (w.startsWith("s:")) return text(Integer.parseInt(w.substring(2)));
            if (w.startsWith("d:")) return doubles(range(w.substring(2)));
            if (w.startsWith("f:")) return floats(valueOrRange(w.substring(2)));
            if (w.matches("b[1-4]:.*")) return bytes(w.charAt(1) - '0', range(w.substring(3)));
            if (w.contains("|")) return choice(Arrays.stream(w.split("\\|", -1)).mapToInt(Integer::parseInt).toArray());
            return ints(valueOrRange(w));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** The two ends of a range. The first may begin with a minus. */
    private static String[] range(String w) {
        int dots = w.indexOf("..", 1);
        if (dots < 0) throw new NumberFormatException(w + " is no range");
        return new String[] {w.substring(0, dots), w.substring(dots + 2)};
    }

    private static String[] valueOrRange(String w) { return w.contains("..") ? range(w) : new String[] {w, w}; }

    private static Word ints(String[] ends) {
        int min = Integer.parseInt(ends[0]), max = Integer.parseInt(ends[1]);
        return min > max ? null : (words, at) -> words[at] >= min && words[at] <= max ? 1 : 0;
    }

    private static Word choice(int[] values) {
        return (words, at) -> {
            for (int v : values) if (v == words[at]) return 1;
            return 0;
        };
    }

    /** The {@code n} low bytes of a word, nothing in the ones above. */
    private static Word bytes(int n, String[] ends) {
        int min = Integer.parseInt(ends[0]), max = Integer.parseInt(ends[1]);
        if (min < 0 || min > max || max > 255) return null;
        return (words, at) -> {
            for (int i = 0; i < 4; i++) {
                int b = (words[at] >>> (8 * i)) & 0xff;
                if (i < n ? b < min || b > max : b != 0) return 0;
            }
            return 1;
        };
    }

    /** By value. Where nothing below zero is allowed, -0.0 is not either. No number and an endless one are in no range. */
    private static Word floats(String[] ends) {
        float min = finite(Float.parseFloat(ends[0])), max = finite(Float.parseFloat(ends[1]));
        if (min >= 0 && Float.compare(min, 0f) < 0 || Float.compare(min, max) > 0) return null;
        return (words, at) -> {
            float x = Float.intBitsToFloat(words[at]);
            return x >= min && x <= max && (min < 0 || words[at] >= 0) ? 1 : 0;
        };
    }

    /** Two words, the low half first. */
    private static Word doubles(String[] ends) {
        double min = Double.parseDouble(ends[0]), max = Double.parseDouble(ends[1]);
        if (!Double.isFinite(min) || !Double.isFinite(max) || min > max) return null;
        return (words, at) -> {
            if (at + 1 >= words.length) return 0;
            double x = Double.longBitsToDouble((words[at] & 0xffffffffL) | ((long) words[at + 1] << 32));
            return x >= min && x <= max ? 2 : 0;
        };
    }

    /** The number of chars, then the chars. */
    private static Word text(int most) { return most <= 0 ? null : (words, at) -> words[at] < 0 || words[at] > most ? 0 : 1 + stringWords(words[at]); }

    /** The int32 words of a string's chars after its length word: (chars + 1) UTF-16 units, padded to 4 bytes. */
    static int stringWords(int chars) { return ((chars + 1) * 2 + 3) / 4; }

    private static float finite(float f) {
        if (!Float.isFinite(f)) throw new NumberFormatException(f + " is no end of a range");
        return f;
    }
}
