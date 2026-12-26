// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.hal;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.os.Wire;

import org.junit.jupiter.api.DynamicTest;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * What a client says to the vendor and what the app gets for it, call by call: a line "C " with the call, below it every transaction (interface, code,
 * flags, each word) and at last the result or the exception. One session is in golden/, from a client that ran on a projector, another is played now.
 */
final class Session {
    interface Call { Object run() throws Exception; }

    /** A line at the margin and those below it, and the heading ("# ...") above. */
    private static final class Entry {
        final String under, title;
        final List<String> below = new ArrayList<>();

        Entry(String under, String title) {
            this.under = under;
            this.title = title;
        }

        /** The calls of one member are one test: the title up to the types of its arguments, in a played session its first word. */
        String part() {
            String t = title.startsWith("C ") ? title.substring(2) : title;
            return under + ": " + (under.startsWith("pass") && t.contains(")") ? t.substring(0, t.indexOf(')') + 1) : t.split(" ")[0]);
        }
    }

    private final List<Entry> entries = new ArrayList<>();
    private String under = "start";

    void heading(String text) {
        under = text;
        entries.add(new Entry(under, "# " + text));
    }

    void line(String text) { entries.add(new Entry(under, text)); }

    /** One call: the vendor answers with the pattern of {@code seed}. */
    void call(String title, int seed, Call c) {
        Entry e = new Entry(under, "C " + title);
        Wire.LOG.clear();
        Wire.reset(seed);
        String result;
        try {
            result = "= " + value(c.run());
        } catch (Throwable t) {
            Throwable x = t instanceof InvocationTargetException ? t.getCause() : t;
            result = "! " + x.getClass().getSimpleName() + ": " + x.getMessage();
        }
        Wire.SCRIPT.clear();
        e.below.addAll(Wire.LOG);
        e.below.add(result);
        entries.add(e);
    }

    /** One line more below the last call. */
    void below(String text) { entries.get(entries.size() - 1).below.add(text); }

    static String value(Object v) {
        if (v instanceof int[]) return Arrays.toString((int[]) v);
        if (v instanceof float[]) return Arrays.toString((float[]) v);
        if (v instanceof String[]) return Arrays.toString((String[]) v);
        return String.valueOf(v);
    }

    // ------------------------------------------------------------------ one against the other
    private static Session recorded(String name) throws IOException {
        Session s = new Session();
        for (String line : Files.readAllLines(Path.of(System.getProperty("wire.golden")).resolve(name))) {
            if (line.startsWith("# ")) s.heading(line.substring(2));
            else if (line.startsWith("  ")) s.below(line.substring(2));
            else s.line(line);
        }
        return s;
    }

    /** For a change that is meant: the session of now, in the form of the recorded ones. */
    private void leave(String name) throws IOException {
        StringBuilder s = new StringBuilder();
        for (Entry e : entries) {
            s.append(e.title).append('\n');
            for (String l : e.below) s.append("  ").append(l).append('\n');
        }
        Path out = Path.of(System.getProperty("wire.now")).resolve(name);
        Files.createDirectories(out.getParent());
        Files.writeString(out, s);
    }

    private Map<String, List<Entry>> parts(boolean whole) {
        Map<String, List<Entry>> parts = new LinkedHashMap<>();
        for (Entry e : entries) parts.computeIfAbsent(whole ? e.title : e.part(), p -> new ArrayList<>()).add(e);
        return parts;
    }

    /** A test for each member of the client. What an exception says is a text for the log, its class is not. */
    Stream<DynamicTest> isAsRecorded(String name) { return compared(name, false); }

    /** A test for each call, and every word counts. */
    Stream<DynamicTest> isExactlyAsRecorded(String name) { return compared(name, true); }

    private Stream<DynamicTest> compared(String name, boolean exactly) {
        Map<String, List<Entry>> then, now = parts(exactly);
        try {
            leave(name);
            then = recorded(name).parts(exactly);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Set<String> all = new LinkedHashSet<>(then.keySet());
        all.addAll(now.keySet());
        return all.stream().map(part -> DynamicTest.dynamicTest(part, () -> {
            assertWithMessage("a call that is not recorded. The session of now, to copy over the one in test/wire/golden: %s", Path.of(System.getProperty("wire.now")).resolve(name).toAbsolutePath().normalize()).that(then).containsKey(part);
            assertWithMessage("still there").that(now).containsKey(part);
            assertThat(titles(now.get(part))).isEqualTo(titles(then.get(part)));
            for (int i = 0; i < then.get(part).size(); i++) {
                Entry was = then.get(part).get(i), is = now.get(part).get(i);
                if (!exactly && !sayable(was, is)) continue;
                assertWithMessage(is.title).that(exactly ? is.below : loose(is.below)).isEqualTo(exactly ? was.below : loose(was.below));
            }
        }));
    }

    private static List<String> titles(List<Entry> entries) {
        List<String> t = new ArrayList<>();
        for (Entry e : entries) t.add(e.title);
        return t;
    }

    /** False for a call that the client of now has no words for. The recorded one failed too then, and nothing was sent. */
    private static boolean sayable(Entry was, Entry is) {
        return !is.below.toString().contains("! Unrepresentable:") || !was.below.get(was.below.size() - 1).startsWith("! ") || (was.below + "" + is.below).contains("TX ");
    }

    private static List<String> loose(List<String> lines) {
        List<String> l = new ArrayList<>();
        for (String s : lines) l.add(s.startsWith("! ") ? s.split(":", 2)[0] : s);
        return l;
    }

    // ------------------------------------------------------------------ the arguments
    /**
     * The arguments that a member is called with, from the values of each parameter ({@code all}, and {@code few} where a number has too many): every
     * combination of all if they are 100 at most, else of the few if they are 400 at most, else one parameter after the other.
     */
    static List<Object[]> cases(Object[][] all, Object[][] few, int[] bases, java.util.function.Function<Object[], String> show) {
        List<Object[]> out = new ArrayList<>();
        for (Object[][] v : new Object[][][] {all, few}) {
            long n = 1;
            for (Object[] x : v) n *= x.length;
            if (n > (v == all ? 100 : 400)) continue;
            product(v, 0, new Object[v.length], out);
            return out;
        }
        Set<String> seen = new java.util.HashSet<>();
        for (int base : bases) {
            for (int i = 0; i < all.length; i++) {
                Object[][] w = new Object[all.length][];
                for (int j = 0; j < all.length; j++) w[j] = j == i ? few[j] : new Object[] {few[j] != all[j] ? (Object) base : all[j][Math.abs(base) % all[j].length]};
                List<Object[]> some = new ArrayList<>();
                product(w, 0, new Object[all.length], some);
                for (Object[] c : some) if (seen.add(show.apply(c))) out.add(c);
            }
        }
        return out;
    }

    private static void product(Object[][] v, int i, Object[] cur, List<Object[]> out) {
        if (i == v.length) {
            out.add(cur.clone());
            return;
        }
        for (Object x : v[i]) {
            cur[i] = x;
            product(v, i + 1, cur, out);
        }
    }

    static Object[] box(int... v) { return Arrays.stream(v).boxed().toArray(); }

    static byte[] ints(int... v) {
        byte[] b = new byte[v.length * 4];
        for (int i = 0; i < v.length; i++) for (int k = 0; k < 4; k++) b[i * 4 + k] = (byte) (v[i] >> (8 * k));
        return b;
    }

    static byte[] floats(float... v) {
        int[] i = new int[v.length];
        for (int k = 0; k < v.length; k++) i[k] = Float.floatToIntBits(v[k]);
        return ints(i);
    }

    static byte[] unhex(String s) { return java.util.HexFormat.of().parseHex(s); }

    /** The picture modes of the model, as the app has them at its start. */
    static void loadModes() {
        org.lumen.projector.picture.PictureModes.load(() -> Files.newInputStream(Path.of(System.getProperty("wire.modes"))));
    }
}
