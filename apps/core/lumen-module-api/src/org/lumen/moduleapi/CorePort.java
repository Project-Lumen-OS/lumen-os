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

    /** A call with one argument. */
    default Map<String, Object> call(String op, String key, Object value) { return call(op, args(key, value)); }

    /** The value of the caller's own menu row {@code id}, the user's choice or the row's default; null: Core gave none. */
    default String row(String id) { return s(call(CoreProtocol.CAP_ROWS + "." + CoreProtocol.ROWS_VALUE, CoreProtocol.KEY_ID, id), CoreProtocol.KEY_VALUE); }

    /**
     * The caller's own row {@code id} shows {@code value} from now on (level 6); true when Core took it. It comes back as an event
     * {@link CoreProtocol#EV_FEATURE}, as a choice of the user does.
     */
    default boolean row(String id, String value) {
        Map<String, Object> a = args(CoreProtocol.KEY_ID, id);
        a.put(CoreProtocol.KEY_VALUE, value);
        return ok(call(CoreProtocol.CAP_ROWS + "." + CoreProtocol.ROWS_SET, a));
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
        Map<String, Object> a = args(CoreProtocol.KEY_KEY, key);
        if (value == null) return ok(call(CoreProtocol.CAP_SETTINGS + ".remove", a));
        a.put(CoreProtocol.KEY_VALUE, value);
        return ok(call(CoreProtocol.CAP_SETTINGS + ".put", a));
    }

    /** The arguments of a call, one so far; the caller may put more. */
    static Map<String, Object> args(String key, Object value) {
        Map<String, Object> a = new HashMap<>();
        a.put(key, value);
        return a;
    }

    static boolean ok(Map<String, Object> r) {
        return r != null && Boolean.TRUE.equals(r.get(CoreProtocol.KEY_OK));
    }

    /** An int of an answer, {@code none} when missing. */
    static int i(Map<String, Object> r, String key, int none) {
        Object v = r == null ? null : r.get(key);
        return v instanceof Integer ? (Integer) v : v instanceof Long ? (int) (long) (Long) v : none;
    }

    /** A boolean of an answer, false when missing. */
    static boolean b(Map<String, Object> r, String key) {
        return r != null && Boolean.TRUE.equals(r.get(key));
    }

    /** A text of an answer, null when missing. */
    static String s(Map<String, Object> r, String key) {
        Object v = r == null ? null : r.get(key);
        return v instanceof String ? (String) v : null;
    }

    /** Whether {@code caps}, the answer of {@link CoreProtocol#OP_CAPS}, lists {@code capability} with {@code verb} on this unit. */
    static boolean has(Map<String, Object> caps, String capability, String verb) {
        Object names = caps == null ? null : caps.get(CoreProtocol.KEY_NAMES), verbs = caps == null ? null : caps.get(CoreProtocol.KEY_VERBS);
        if (!(names instanceof String[]) || !(verbs instanceof String[])) return false;
        int k = Arrays.asList((String[]) names).indexOf(capability);
        return k >= 0 && k < ((String[]) verbs).length && Arrays.asList(((String[]) verbs)[k].split("\\|")).contains(verb);
    }
}
