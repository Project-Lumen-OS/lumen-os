// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.hal;

import static com.google.common.truth.Truth.assertWithMessage;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The numbers that a call to the vendor may carry, as its table writes them: "1..10", "5,10;18,1". A line with a mistake lets nothing through. */
public final class ArgSpecTest {
    /** Every test reads its lines anew. */
    @BeforeEach
    void nothingRead() { ArgSpec.READ.clear(); }

    /** The words of a parcel for these arguments. */
    private static int[] words(Object... args) {
        List<Integer> w = new ArrayList<>();
        for (Object o : args) {
            if (o instanceof Integer) w.add((Integer) o);
            if (o instanceof Float) w.add(Float.floatToIntBits((Float) o));
            if (o instanceof Double) {
                long bits = Double.doubleToRawLongBits((Double) o);
                w.add((int) bits);
                w.add((int) (bits >>> 32));
            }
            if (o instanceof String) for (int x : ParcelWords.string16((String) o)) w.add(x);
        }
        return w.stream().mapToInt(Integer::intValue).toArray();
    }

    private static void takes(String spec, Object[]... all) {
        for (Object[] a : all) assertWithMessage(spec + " and " + java.util.Arrays.toString(a)).that(ArgSpec.matches(spec, words(a))).isTrue();
    }

    private static void refuses(String spec, Object[]... all) {
        assertWithMessage(spec).that(ArgSpec.error(spec)).isNull();
        for (Object[] a : all) assertWithMessage(spec + " and " + java.util.Arrays.toString(a)).that(ArgSpec.matches(spec, words(a))).isFalse();
    }

    private static Object[] a(Object... args) { return args; }

    @Test
    void numbersAndRanges() {
        takes("50", a(50));
        refuses("50", a(49), a(51), a(), a(50, 50));
        takes("1..10", a(1), a(10));
        refuses("1..10", a(0), a(11));
        takes("-16..0", a(-16), a(0));
        refuses("-16..0", a(1), a(-17));
        takes("5,10;11,10;18,1", a(5, 10), a(18, 1));
        refuses("5,10;11,10;18,1", a(18, 10), a(5));
        takes("-", a());
        refuses("-", a(0));
        takes("-;7", a(), a(7));
    }

    @Test
    void oneOfAList() {
        takes("80|90|300", a(80), a(90), a(300));
        refuses("80|90|300", a(85), a(301), a(79));
        takes("-1|4", a(-1), a(4));
    }

    /** Four bytes in a word, the first one lowest, and nothing in the bytes that do not count. */
    @Test
    void bytesInAWord() {
        takes("b4:0..100", a(0x64003200), a(0));
        refuses("b4:0..100", a(0x65000000), a(0x00006500), a(-1));
        takes("b3:0..100", a(0x00646464));
        refuses("b3:0..100", a(0x01646464));
        takes("b1:5..6", a(5), a(6));
        refuses("b1:5..6", a(4), a(7), a(0x105));
        takes("b4:0..255", a(-1));
    }

    @Test
    void brokenNumbers() {
        takes("1..5,f:0;13,f:0", a(5, 0f), a(13, 0f));
        refuses("1..5,f:0;13,f:0", a(3, 1f), a(6, 0f), a(3, 0.5f));
        takes("f:1", a(1f));
        refuses("f:1", a(1));
        String turn = "5..6,f:0.5..90";
        takes(turn, a(5, 0.5f), a(6, 90f), a(6, 12.5f));
        refuses(turn, a(5, 0.25f), a(5, 90.5f), a(5, -1f), a(5, 0f), a(7, 1f), a(5, Float.NaN), a(5));
        takes("f:0..1", a(0f), a(1f));
        refuses("f:0..1", a(-0f));
        String hall = "9..10,f:-5000..5000";
        takes(hall, a(9, -1f), a(10, -5000f), a(10, 5000f), a(9, -0f));
        refuses(hall, a(9, -5000.5f), a(9, 5000.5f), a(9, Float.NaN), a(9, Float.NEGATIVE_INFINITY), a(9, Float.POSITIVE_INFINITY));
        takes("f:-5..-1", a(-5f), a(-3f), a(-1f));
        refuses("f:-5..-1", a(-0.5f), a(-5.5f));
    }

    @Test
    void longBrokenNumbers() {
        String tune = "d:-0.02..0.02";
        takes(tune, a(-0.02), a(0.02), a(0.0), a(-0.0), a(-0.006), a(0.0035));
        refuses(tune, a(0.0201), a(-0.03), a(Double.NaN), a(Double.POSITIVE_INFINITY), a(Double.NEGATIVE_INFINITY), a(), a(0.01, 7));
        int[] w = words(0.01);
        assertWithMessage("cut").that(ArgSpec.matches(tune, new int[] {w[0]})).isFalse();
        assertWithMessage("its halves the other way round").that(ArgSpec.matches(tune, new int[] {w[1], w[0]})).isFalse();
        takes("d:0..1,5", a(0.5, 5));
    }

    @Test
    void texts() {
        String name = "1..999,s:512";
        takes(name, a(4, "ab"), a(4, "abc"), a(1, ""), a(999, "{\"id\":999,\"name\":\"Wall\"}"), a(4, "x".repeat(512)));
        refuses(name, a(4, "x".repeat(513)), a(0, "a"), a(1000, "a"), a(4, -1), a(4, "ab", 7), a(4));
        int[] cut = java.util.Arrays.copyOf(words(4, "abcdef"), 3);
        assertWithMessage("cut").that(ArgSpec.matches(name, cut)).isFalse();
        takes("s:4,7", a("ab", 7), a("abc", 7));
    }

    @Test
    void aLineWithAMistakeTakesNothing() {
        for (String bad : new String[] {null, "", "1;", ";1", "1,", "x", "3..1", "1..", "1|", "|2", "1|2..3", "b0:0..1", "b5:0..1", "b4:5..3", "b4:0..256", "b4:-1..5", "b4:7", "f:", "f:x", "f:2..1",
                "f:-0.0..1", "f:..1", "f:1..", "f:0..NaN", "f:-1..-2", "f:Infinity", "s:0", "s:x", "s:-1", "d:0.02..-0.02", "d:..1", "d:1..", "d:1", "d:x..1", "d:0..NaN", "d:0..Infinity",
                "d:NaN..1", "d:-Infinity..1", "d:"}) {
            assertWithMessage(bad).that(ArgSpec.error(bad)).isNotEmpty();
            assertWithMessage(bad).that(ArgSpec.matches(bad, new int[] {1})).isFalse();
            assertWithMessage(bad).that(ArgSpec.matches(bad, new int[0])).isFalse();
        }
        assertWithMessage("no arguments known").that(ArgSpec.matches("1", null)).isFalse();
        for (String good : new String[] {"0..1,1..2", "f:-1..2", "d:-1..-0.5", "b1:0..0", "s:1", "3..3", "f:0..0", "f:1..1", "f:-1..-1", "d:1..1"}) assertWithMessage(good).that(ArgSpec.error(good)).isNull();
    }
}
