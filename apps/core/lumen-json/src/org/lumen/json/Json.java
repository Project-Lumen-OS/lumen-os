// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.json;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * JSON, read and written the way Gson does by default, which the clients of the projector expect: reading is lenient (single
 * quotes and bare words; the open Home Assistant client sends Python's str(dict)), a
 * number keeps its text ({@link Num}), and the whole text must be one value. Writing keeps the field order it is
 * given, leaves out the null fields of an {@link Obj} (those of a Map stay) and escapes like Gson's default writer (HTML characters as \\u00XX). Nesting deeper than
 * {@link #MAX_DEPTH} is refused: the reader recurses, and any LAN host could otherwise end the projector app's
 * process with a deep enough message.
 */
public final class Json {
    /** The messages of the clients nest 3 deep. */
    static final int MAX_DEPTH = 32;

    private final String s;
    private int i;
    private int depth;

    private Json(String s) {
        this.s = s;
    }

    /** A number of the text, kept as written: the reader of a field says whether it is an int, a text or a double. */
    public static final class Num {
        public final String text;

        Num(String text) {
            this.text = text;
        }

        @Override public String toString() {
            return text;
        }
    }

    /** Thrown for text that is not one JSON value, and by a reader that wanted another value. */
    public static final class BadJson extends Exception {
        private static final long serialVersionUID = 1L;

        public BadJson(String why) {
            super(why);
        }
    }

    /** The one value of the text: Map, List, String, Num, Boolean or null. */
    public static Object parse(String text) throws BadJson {
        if (text == null) throw new BadJson("null");
        Json j = new Json(text);
        Object v = j.value();
        j.space();
        if (j.i != j.s.length()) throw new BadJson("text after the value at " + j.i);
        return v;
    }

    private void space() {
        while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
    }

    private Object value() throws BadJson {
        space();
        if (i >= s.length()) throw new BadJson("end of text");
        char c = s.charAt(i);
        if (c != '{' && c != '[') return c == '"' || c == '\'' ? quoted() : bare();
        if (++depth > MAX_DEPTH) throw new BadJson("nested deeper than " + MAX_DEPTH);
        Object v = c == '{' ? object() : array();
        depth--;
        return v;
    }

    private Map<String, Object> object() throws BadJson {
        Map<String, Object> m = new LinkedHashMap<>();
        i++;
        space();
        if (peek('}')) return m;
        while (true) {
            space();
            String name = peekQuote() ? quoted() : word();
            space();
            expect(':');
            m.put(name, value());
            space();
            if (peek('}')) return m;
            expect(',');
        }
    }

    private List<Object> array() throws BadJson {
        List<Object> l = new ArrayList<>();
        i++;
        space();
        if (peek(']')) return l;
        while (true) {
            l.add(value());
            space();
            if (peek(']')) return l;
            expect(',');
        }
    }

    private boolean peekQuote() {
        return i < s.length() && (s.charAt(i) == '"' || s.charAt(i) == '\'');
    }

    private boolean peek(char c) {
        if (i < s.length() && s.charAt(i) == c) {
            i++;
            return true;
        }
        return false;
    }

    private void expect(char c) throws BadJson {
        if (!peek(c)) throw new BadJson("want '" + c + "' at " + i);
    }

    private String quoted() throws BadJson {
        char q = s.charAt(i++);
        StringBuilder b = new StringBuilder();
        while (i < s.length()) {
            char c = s.charAt(i++);
            if (c == q) return b.toString();
            if (c != '\\') {
                b.append(c);
                continue;
            }
            if (i >= s.length()) break;
            char e = s.charAt(i++);
            switch (e) {
                case 'n': b.append('\n'); break;
                case 't': b.append('\t'); break;
                case 'r': b.append('\r'); break;
                case 'b': b.append('\b'); break;
                case 'f': b.append('\f'); break;
                case 'u':
                    if (i + 4 > s.length()) throw new BadJson("short \\u escape");
                    try {
                        b.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                    } catch (NumberFormatException x) {
                        throw new BadJson("bad \\u escape");
                    }
                    i += 4;
                    break;
                default: b.append(e);
            }
        }
        throw new BadJson("unterminated string");
    }

    /** A bare word: a name, true, false, null, a number or (lenient) a bare string. */
    private String word() throws BadJson {
        int a = i;
        while (i < s.length() && "{}[]:,\"' \t\r\n".indexOf(s.charAt(i)) < 0) i++;
        if (a == i) throw new BadJson("empty word at " + a);
        return s.substring(a, i);
    }

    private Object bare() throws BadJson {
        String w = word();
        switch (w) {
            case "true": return Boolean.TRUE;
            case "false": return Boolean.FALSE;
            case "null": return null;
            default: return isNumber(w) ? new Num(w) : w;
        }
    }

    private static boolean isNumber(String w) {
        return w.matches("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?");
    }

    /** The text under {@code name} of an object that was read, or {@code def} when there is none. */
    public static String str(Map<?, ?> object, String name, String def) {
        Object v = field(object, name);
        return v instanceof String ? (String) v : def;
    }

    public static boolean bool(Map<?, ?> object, String name, boolean def) {
        Object v = field(object, name);
        return v instanceof Boolean ? (Boolean) v : def;
    }

    /** The whole number under {@code name}, or {@code def}: also for one with a fraction or a text. */
    public static long num(Map<?, ?> object, String name, long def) {
        Object v = field(object, name);
        try {
            return v instanceof Num ? Long.parseLong(((Num) v).text) : def;
        } catch (NumberFormatException e) {
            return def;
        }
    }

    /** The texts of the array under {@code name} (other entries skipped), empty when there is none. */
    public static List<String> strings(Map<?, ?> object, String name) {
        List<String> out = new ArrayList<>();
        Object v = field(object, name);
        if (v instanceof List) for (Object o : (List<?>) v) if (o instanceof String) out.add((String) o);
        return out;
    }

    private static Object field(Map<?, ?> object, String name) {
        return object == null ? null : object.get(name);
    }

    /**
     * An object written in the order its fields are put; a null field is left out, as Gson leaves it out. A List value
     * is written as an array, a Map as an object with all its fields.
     */
    public static final class Obj {
        private final StringBuilder b = new StringBuilder("{");
        private boolean first = true;

        public Obj put(String name, Object value) {
            if (value == null) return this;
            b.append(first ? "" : ",");
            first = false;
            quote(b, name);
            b.append(':');
            value(b, value);
            return this;
        }

        @Override public String toString() {
            return b + "}";
        }
    }

    /** {@code v} alone as text, written as the value of a field is: the list of objects that a setting holds. */
    public static String text(Object v) {
        StringBuilder b = new StringBuilder();
        value(b, v);
        return b.toString();
    }

    /** A value: a String quoted, a List as an array of such values, a Map as an object, an Obj, a number or a boolean as written. */
    static void value(StringBuilder b, Object v) {
        if (v instanceof String) {
            quote(b, (String) v);
        } else if (v instanceof List) {
            b.append('[');
            boolean first = true;
            for (Object e : (List<?>) v) {
                b.append(first ? "" : ",");
                first = false;
                value(b, e);
            }
            b.append(']');
        } else if (v instanceof Map) {
            b.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> e : ((Map<?, ?>) v).entrySet()) {
                b.append(first ? "" : ",");
                first = false;
                quote(b, String.valueOf(e.getKey()));
                b.append(':');
                value(b, e.getValue());
            }
            b.append('}');
        } else {
            b.append(String.valueOf(v));
        }
    }

    /** Gson's default string escape (JsonWriter with HTML-safe replacement characters). */
    static void quote(StringBuilder b, String v) {
        b.append('"');
        for (int k = 0; k < v.length(); k++) {
            char c = v.charAt(k);
            switch (c) {
                case '"': b.append("\\\""); break;
                case '\\': b.append("\\\\"); break;
                case '\t': b.append("\\t"); break;
                case '\b': b.append("\\b"); break;
                case '\n': b.append("\\n"); break;
                case '\r': b.append("\\r"); break;
                case '\f': b.append("\\f"); break;
                case '<': case '>': case '&': case '=': case '\'': case '\u2028': case '\u2029':
                    b.append(String.format("\\u%04x", (int) c));
                    break;
                default:
                    if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
                    else b.append(c);
            }
        }
        b.append('"');
    }
}
