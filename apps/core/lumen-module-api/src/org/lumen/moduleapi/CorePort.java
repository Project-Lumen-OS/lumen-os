// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.moduleapi;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * One Lumen Core operation as a module sees it (CoreProtocol): the operation and its arguments in, the answer out
 * ({@link CoreProtocol#KEY_OK} and the result keys, or {@link CoreProtocol#KEY_ERROR}). On Android it is the Core's
 * provider (CoreClient.port); in host tests it is Core itself, so a module's code runs the same against both. What every
 * module asks of Core for itself, its rows, the line under them and its store, has a method here. Plain Java.
 */
public interface CorePort {
    /** One call; never null (a failed call answers ok = false). Blocks: never on a main thread. */
    Map<String, Object> call(String op, Map<String, Object> args);

    /** A call without arguments. */
    default Map<String, Object> call(String op) { return call(op, new HashMap<>()); }

    /** A call with one argument, or with more of them: a key and its value behind each other. */
    default Map<String, Object> call(String op, String key, Object value, Object... more) { return call(op, args(key, value, more)); }

    /** The value of the caller's own menu row {@code id}, the user's choice or the row's default; null: Core gave none. */
    default String row(String id) { return s(call(CoreProtocol.CAP_ROWS + "." + CoreProtocol.ROWS_VALUE, CoreProtocol.KEY_ID, id), CoreProtocol.KEY_VALUE); }

    /**
     * The caller's own row {@code id} shows {@code value} from now on (level 6); true when Core took it. It comes back as an event
     * {@link CoreProtocol#EV_FEATURE}, as a choice of the user does.
     */
    default boolean row(String id, String value) {
        return ok(call(CoreProtocol.CAP_ROWS + "." + CoreProtocol.ROWS_SET, CoreProtocol.KEY_ID, id, CoreProtocol.KEY_VALUE, value));
    }

    /** The line under the caller's row {@code id} while the module runs (level 5); null gives the row its own text back. */
    default void note(String id, String text) { setting(CoreProtocol.noteKey(id), text); }

    /** A value of the caller's store in Core, null when there is none or Core does not answer. */
    default String setting(String key) {
        Map<String, Object> r = call(CoreProtocol.CAP_SETTINGS + ".get", CoreProtocol.KEY_KEY, key);
        return ok(r) ? s(r, CoreProtocol.KEY_VALUE) : null;
    }

    /** Keeps {@code value} in the caller's store in Core, null takes the key away; true when Core did it. */
    default boolean setting(String key, String value) {
        if (value == null) return ok(call(CoreProtocol.CAP_SETTINGS + ".remove", CoreProtocol.KEY_KEY, key));
        return ok(call(CoreProtocol.CAP_SETTINGS + ".put", CoreProtocol.KEY_KEY, key, CoreProtocol.KEY_VALUE, value));
    }

    /** The arguments of a call: a key and its value, and perhaps more of them behind each other. The caller may put more. */
    static Map<String, Object> args(String key, Object value, Object... more) {
        Map<String, Object> a = new HashMap<>();
        a.put(key, value);
        for (int k = 0; k < more.length; k += 2) a.put((String) more[k], more[k + 1]);
        return a;
    }

    // ---- the values of an answer by their type; Core reads the arguments of a call with them too. One that is missing and one of another type are the same: not there

    static boolean ok(Map<String, Object> r) { return b(r, CoreProtocol.KEY_OK); }

    /** Core did what was asked: no refusal, no other module that has it, and not too soon after the last time. */
    static boolean done(Map<String, Object> r) {
        return ok(r) && !b(r, CoreProtocol.KEY_REFUSED) && !b(r, CoreProtocol.KEY_BUSY) && !b(r, CoreProtocol.KEY_LIMITED);
    }

    /** A whole number, {@code none} when missing. */
    static int i(Map<String, Object> r, String key, int none) {
        Object v = value(r, key);
        return v instanceof Integer n ? n : v instanceof Long n ? (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, n)) : none;
    }

    /** A yes, false when missing. */
    static boolean b(Map<String, Object> r, String key) { return Boolean.TRUE.equals(value(r, key)); }

    /** A text, null when missing. */
    static String s(Map<String, Object> r, String key) { return value(r, key) instanceof String v ? v : null; }

    /** A list of texts, empty when missing. */
    static String[] texts(Map<String, Object> r, String key) { return value(r, key) instanceof String[] v ? v : new String[0]; }

    /** A list of whole numbers, empty when missing. */
    static int[] numbers(Map<String, Object> r, String key) { return value(r, key) instanceof int[] v ? v : new int[0]; }

    private static Object value(Map<String, Object> r, String key) { return r == null ? null : r.get(key); }

    /** Whether {@code caps}, the answer of {@link CoreProtocol#OP_CAPS}, lists {@code capability} with {@code verb} on this unit. */
    static boolean has(Map<String, Object> caps, String capability, String verb) {
        return Arrays.asList(of(caps, CoreProtocol.KEY_VERBS, capability).split("\\|")).contains(verb);
    }

    /** What {@code caps} says of the limit {@code name} of {@code capability} on this unit, null when it has none of that name. */
    static String limit(Map<String, Object> caps, String capability, String name) {
        for (String limit : of(caps, CoreProtocol.KEY_LIMITS, capability).split(";")) if (limit.startsWith(name + "=")) return limit.substring(name.length() + 1);
        return null;
    }

    /** The entry of {@code capability} in the list {@code key} of {@code caps}, "" when it has none. */
    private static String of(Map<String, Object> caps, String key, String capability) {
        int k = Arrays.asList(texts(caps, CoreProtocol.KEY_NAMES)).indexOf(capability);
        String[] list = texts(caps, key);
        return k >= 0 && k < list.length ? list[k] : "";
    }
}
